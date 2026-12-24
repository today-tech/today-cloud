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

package infra.cloud.serialize.support;

import com.google.protobuf.StringValue;

import org.junit.jupiter.api.Test;

import java.util.List;

import infra.cloud.service.ServiceMetadata;
import infra.cloud.service.ServiceMethod;
import infra.context.annotation.AnnotationConfigApplicationContext;
import infra.core.MethodParameter;

import static org.assertj.core.api.Assertions.assertThat;

class ProtobufArgumentSerializationConfigurationTests {

  @Test
  void registersConcreteSerializerForArgumentsOnly() throws NoSuchMethodException {
    var method = ProtobufService.class.getMethod("echo", StringValue.class);
    var metadata = new ServiceMetadata("protobuf", null, List.of(ProtobufService.class.getName()));
    var serviceMethod = new ServiceMethod(metadata, ProtobufService.class, method);

    try (var context = new AnnotationConfigApplicationContext(ProtobufArgumentSerializationConfiguration.class)) {
      var serialization = context.getBean(ProtobufArgumentSerialization.class);
      assertThat(serialization.supportsArgument(new MethodParameter(method, 0))).isTrue();
      assertThat(serialization.supportsReturnValue(serviceMethod)).isFalse();
    }

    assertThat(new ProtobufArgumentSerialization().supportsReturnValue(serviceMethod)).isTrue();
  }

  interface ProtobufService {

    StringValue echo(StringValue value);

  }

}
