/*
 * Copyright 2021 - 2026 the TODAY authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package infra.service.remoting.core;

import org.jspecify.annotations.Nullable;
import org.reactivestreams.Subscription;

import java.util.concurrent.atomic.AtomicLongFieldUpdater;

import infra.service.remoting.Payload;
import infra.service.remoting.frame.FrameType;
import infra.service.remoting.plugins.RequestInterceptor;
import io.netty.util.IllegalReferenceCountException;
import reactor.core.CoreSubscriber;
import reactor.core.Exceptions;
import reactor.core.Scannable;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Operators;

import static infra.service.remoting.core.PayloadValidationUtils.INVALID_PAYLOAD_ERROR_MESSAGE;
import static infra.service.remoting.core.PayloadValidationUtils.isValid;
import static infra.service.remoting.core.SendUtils.sendReleasingPayload;
import static infra.service.remoting.core.StateUtils.isReadyToSendFirstFrame;
import static infra.service.remoting.core.StateUtils.isSubscribedOrTerminated;
import static infra.service.remoting.core.StateUtils.isTerminated;
import static infra.service.remoting.core.StateUtils.lazyTerminate;
import static infra.service.remoting.core.StateUtils.markReadyToSendFirstFrame;
import static infra.service.remoting.core.StateUtils.markSubscribed;
import static infra.service.remoting.core.StateUtils.markTerminated;

final class SlowFireAndForgetRequesterMono extends Mono<Void>
        implements LeasePermitHandler, Subscription, Scannable {

  volatile long state;

  static final AtomicLongFieldUpdater<SlowFireAndForgetRequesterMono> STATE =
          AtomicLongFieldUpdater.newUpdater(SlowFireAndForgetRequesterMono.class, "state");

  final Payload payload;

  final ChannelSupport channel;

  @Nullable
  final RequesterLeaseTracker requesterLeaseTracker;

  CoreSubscriber<? super Void> actual;

  SlowFireAndForgetRequesterMono(Payload payload, ChannelSupport channel) {
    this.payload = payload;
    this.channel = channel;
    this.requesterLeaseTracker = channel.getRequesterLeaseTracker();
  }

  @Override
  public void subscribe(CoreSubscriber<? super Void> actual) {
    final RequesterLeaseTracker requesterLeaseTracker = this.requesterLeaseTracker;
    final boolean leaseEnabled = requesterLeaseTracker != null;
    long previousState = markSubscribed(STATE, this, !leaseEnabled);
    if (isSubscribedOrTerminated(previousState)) {
      final IllegalStateException e =
              new IllegalStateException("FireAndForgetMono allows only a single Subscriber");

      final RequestInterceptor requestInterceptor = channel.requestInterceptor;
      if (requestInterceptor != null) {
        requestInterceptor.onReject(e, FrameType.REQUEST_FNF, null);
      }

      Operators.error(actual, e);
      return;
    }

    final Payload p = this.payload;
    try {
      if (!isValid(channel.mtu, channel.maxFrameLength, p, false)) {
        lazyTerminate(STATE, this);

        final IllegalArgumentException e =
                new IllegalArgumentException(
                        String.format(INVALID_PAYLOAD_ERROR_MESSAGE, channel.maxFrameLength));
        final RequestInterceptor requestInterceptor = channel.requestInterceptor;
        if (requestInterceptor != null) {
          requestInterceptor.onReject(e, FrameType.REQUEST_FNF, p.metadata());
        }

        p.release();

        Operators.error(actual, e);
        return;
      }
    }
    catch (IllegalReferenceCountException e) {
      lazyTerminate(STATE, this);

      final RequestInterceptor requestInterceptor = channel.requestInterceptor;
      if (requestInterceptor != null) {
        requestInterceptor.onReject(e, FrameType.REQUEST_FNF, null);
      }

      Operators.error(actual, e);
      return;
    }

    this.actual = actual;
    actual.onSubscribe(this);

    if (leaseEnabled) {
      requesterLeaseTracker.issue(this);
      return;
    }

    sendFirstFrame(p);
  }

  @Override
  public boolean handlePermit() {
    final long previousState = markReadyToSendFirstFrame(STATE, this);

    if (isTerminated(previousState)) {
      return false;
    }

    sendFirstFrame(this.payload);
    return true;
  }

  void sendFirstFrame(Payload p) {
    final CoreSubscriber<? super Void> actual = this.actual;
    final int streamId;
    try {
      streamId = this.channel.getNextStreamId();
    }
    catch (Throwable t) {
      lazyTerminate(STATE, this);

      final Throwable ut = Exceptions.unwrap(t);
      final RequestInterceptor requestInterceptor = channel.requestInterceptor;
      if (requestInterceptor != null) {
        requestInterceptor.onReject(ut, FrameType.REQUEST_FNF, p.metadata());
      }

      p.release();

      actual.onError(ut);
      return;
    }

    final RequestInterceptor interceptor = channel.requestInterceptor;
    if (interceptor != null) {
      interceptor.onStart(streamId, FrameType.REQUEST_FNF, p.metadata());
    }

    try {
      if (isTerminated(this.state)) {
        p.release();

        if (interceptor != null) {
          interceptor.onCancel(streamId, FrameType.REQUEST_FNF);
        }

        return;
      }

      sendReleasingPayload(
              streamId, FrameType.REQUEST_FNF, channel.mtu, p, channel.connection, channel.allocator, true);
    }
    catch (Throwable e) {
      lazyTerminate(STATE, this);

      if (interceptor != null) {
        interceptor.onTerminate(streamId, FrameType.REQUEST_FNF, e);
      }

      actual.onError(e);
      return;
    }

    lazyTerminate(STATE, this);

    if (interceptor != null) {
      interceptor.onTerminate(streamId, FrameType.REQUEST_FNF, null);
    }

    actual.onComplete();
  }

  @Override
  public void request(long n) {
    // no ops
  }

  @Override
  public void cancel() {
    final long previousState = markTerminated(STATE, this);

    if (isTerminated(previousState)) {
      return;
    }

    if (!isReadyToSendFirstFrame(previousState)) {
      this.payload.release();
    }
  }

  @Override
  public final void handlePermitError(Throwable cause) {
    long previousState = markTerminated(STATE, this);
    if (isTerminated(previousState)) {
      Operators.onErrorDropped(cause, this.actual.currentContext());
      return;
    }

    final Payload p = this.payload;
    final RequestInterceptor requestInterceptor = channel.requestInterceptor;
    if (requestInterceptor != null) {
      requestInterceptor.onReject(cause, FrameType.REQUEST_RESPONSE, p.metadata());
    }

    p.release();

    this.actual.onError(cause);
  }

  @Nullable
  @Override
  public Object scanUnsafe(Attr key) {
    return null; // no particular key to be represented, still useful in hooks
  }

  @Override
  public String stepName() {
    return "source(FireAndForgetMono)";
  }
}
