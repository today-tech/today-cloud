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

package infra.service.remoting.examples.tcp.lease.advanced.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// emulating a worker that process data from the queue
public class Task implements Runnable {
  private static final Logger logger = LoggerFactory.getLogger(Task.class);

  final String message;
  final int processingTime;

  Task(String message, int processingTime) {
    this.message = message;
    this.processingTime = processingTime;
  }

  @Override
  public void run() {
    logger.info("Processing Task[{}]", message);
    try {
      Thread.sleep(processingTime); // emulating processing
    }
    catch (InterruptedException e) {
      throw new RuntimeException(e);
    }
  }
}
