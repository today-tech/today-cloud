# TODAY INFRA Services

[简体中文](README.md) | English

TODAY INFRA Services is a Java distributed service framework based on TODAY INFRA. It serves both service providers and callers, providing service exposure, remote invocation, streaming interaction, service registration, and service discovery.

The current plan is to first complete the foundational distributed service runtime: applications can declare, expose, and call services, then locate available instances through registration and discovery. Configuration management, gateways, resilience, observability, and security will be added in later phases after the runtime foundation is stable.

![Java17](https://img.shields.io/badge/JDK-17+-success.svg)
[![Apache License 2.0](https://img.shields.io/github/license/today-tech/infra-services?color=blue)](./LICENSE)
[![Author](https://img.shields.io/badge/Author-TODAY-blue.svg)](https://github.com/TAKETODAY)

## Product Positioning

```text
TODAY INFRA
├── TODAY Infrastructure
│   └── Java application framework
└── TODAY INFRA Services
    └── Distributed service runtime and service collaboration capabilities
```

TODAY Infrastructure provides application startup, dependency injection, Web, and data access capabilities. TODAY INFRA Services provides service collaboration between applications. It does not replace business applications and does not require applications to use a particular registry or deployment platform.

## Initial Goals

The initial phase focuses on two outcomes:

1. **Service invocation works**: two applications based on TODAY Infrastructure can invoke each other across processes through Java service interfaces, with support for single-value, streaming, and cancellation semantics.
2. **Service instances can be managed**: service providers can register service instances, and callers can discover instances and select available addresses.

The initial phase delivers the following capabilities:

| Area | Deliverables |
| --- | --- |
| Service contracts | Service interface metadata, method identification, invocation results, and cross-process Metadata |
| Service providers | Service interface exposure, method resolution, server-side executors, return-value handling, and server interceptors |
| Service callers | Client proxies, request interceptors, timeouts, cancellation, single-value calls, and streaming calls |
| Remoting | request-response, request-stream, fire-and-forget, request-channel, and TCP/WebSocket transports |
| Encoding | MessagePack support, optional Protobuf argument encoding, and extensible argument and return-value handlers |
| Service registration | Registration contracts, registration lifecycle, startup registration, shutdown deregistration, and registration events |
| Service discovery | Discovery contracts, instance lists, composite discovery, static discovery, and client-side instance selection |
| Build support | BOM, service metadata generation, and client/provider Starters |

## Roadmap

### Phase 0: Foundational Contracts and Remoting

**Goal:** Establish a stable foundation for cross-process invocation without putting service governance concerns directly into the transport layer.

Planned work:

- Fix the service interface metadata, method identifier, and service metadata models;
- Complete the request-response, request-stream, fire-and-forget, and request-channel interaction models;
- Define the start, observation, cancellation, and failure semantics for single-value, streaming, and completion-only results;
- Complete Metadata encoding, decoding, snapshot, and ByteBuf ownership rules;
- Keep Remoting, transport adapters, and service invocation adapters in separate module boundaries;
- Use Local transport to verify invocation semantics and TCP to verify the real cross-process path;
- Verify WebSocket as an optional transport adapter without making WebSocket part of the service invocation contract.

Acceptance criteria:

- The same service interface works in local tests and in a two-process TCP call;
- Observing a single-value result does not execute the service method more than once;
- Streaming calls respect demand, cancellation, and error propagation;
- Invocation Metadata remains safe to read after the inbound Payload has been released;
- Client and server code can replace the transport adapter without knowing its implementation details.

### Phase 1: Service Providers and Remote Invocation

**Goal:** Provide a service invocation runtime that applications can use directly.

Planned work:

- Complete the public interfaces of `infra-service-api`, `infra-service-client`, and `infra-service-provider`;
- Provide service interface declarations, client proxies, and service exposure models;
- Unify the client and server interceptor, request-context, and invocation-result interfaces;
- Provide default TCP client and server configuration;
- Support ordinary values, null values, exceptions, single-value asynchronous results, and streaming results from service methods;
- Provide a service metadata Gradle task that generates `META-INF/service-metadata.properties`;
- Provide `infra-service-starter-client` and `infra-service-starter-provider`;
- Allow an application to select only the client or only the provider role without enabling both roles through one Starter.

Acceptance criteria:

- An application can invoke a remote service by depending only on the client Starter;
- An application can expose a remote service by depending only on the provider Starter;
- Client and provider applications can start and stop independently;
- Callers receive explicit results for invocation timeouts, cancellation, and server-side failures;
- Applications do not need to assemble low-level Remoting, Codec, and service modules manually.

### Phase 2: Service Registration and Discovery

**Goal:** Let callers obtain available instances from a service identifier and let providers register and deregister correctly throughout their lifecycle.

Planned work:

- Define the `ServiceInstance`, `Registration`, `DiscoveryClient`, and `ServiceRegistry` contracts;
- Unify service ID, instance ID, host, port, protocol, version, region, and custom metadata;
- Provide static instance discovery for local development and deployments without a registry;
- Provide a simple HTTP registry example for end-to-end testing;
- Register services after startup and deregister them before shutdown;
- Handle partial registration success, repeated start, repeated stop, and registry unavailability;
- Pass the actual server bind address into the registration process;
- Pass discovery results to the instance selection module instead of putting registry logic into the RPC client;
- Define the startup order of registration, discovery, and service listening lifecycles.

Acceptance criteria:

- A provider registers all exported services after it starts;
- A caller can discover an instance by service ID and complete an invocation;
- A provider deregisters instances that were successfully registered before it stops;
- Service invocation and registration retry behavior have explicit results when the registry is temporarily unavailable;
- Static discovery and HTTP discovery use the same `DiscoveryClient` contract.

### Phase 3: Invocation Resilience and Instance Selection

**Goal:** Handle invocation reliability in a multi-instance environment after service invocation and discovery are stable.

Planned work:

- Round-robin, random, weighted, and same-region-preferred instance selection;
- Instance health status and failure eviction;
- Separate configuration for request, connection, and server processing timeouts;
- Bounded retries, backoff, and idempotency policies;
- Circuit breaking and recovery based on invocation results;
- Concurrency isolation, request queuing, and resource limits;
- Graceful startup, warm-up, shutdown, and connection draining;
- Injectable policies so instance selection and resilience implementations can be replaced.

Acceptance criteria:

- Callers can select another instance according to policy when one instance fails;
- Retries do not silently amplify side effects for non-idempotent operations;
- Timeouts and cancellation release connections, subscriptions, and related resources;
- An instance being taken offline receives no new calls, while in-flight calls follow an explicit draining policy;
- Instance selection policies can be tested independently with an in-memory implementation.

### Phase 4: Dynamic Configuration and Service Entry Points

**Goal:** Provide centralized configuration distribution and external traffic entry for multiple services.

Planned work:

- Externalized configuration separated by application, environment, and cluster;
- Configuration versions, change notifications, and failed-update rollback;
- Access control for sensitive configuration;
- Gateway routing integrated with service discovery;
- HTTP-to-service-invocation adapters;
- Route matching, request forwarding, ingress rate limiting, and WebSocket forwarding;
- Metadata and Trace Context propagation between gateways and service invocations.

Acceptance criteria:

- A service can read controlled external configuration without being repackaged;
- A failed configuration update does not replace the last valid configuration;
- A gateway can route by service ID to discovered instances;
- Gateway errors, timeouts, and cancellation behave consistently with direct service invocation.

### Phase 5: Observability and Security

**Goal:** Make distributed invocations observable, measurable, and protected.

Planned work:

- Micrometer metrics and invocation timing;
- OpenTelemetry Trace Context propagation;
- Log correlation IDs, service names, instance IDs, and invocation outcomes;
- Service health checks and readiness state;
- TLS, mTLS, and service identity;
- Service-to-service authentication, authorization, and permission policies;
- Security audit events and rules for handling sensitive Metadata.

Acceptance criteria:

- A single invocation can be correlated across the client, server, and transport layers;
- Failed invocations distinguish connection failures, timeouts, business exceptions, and cancellation;
- Unauthenticated or unauthorized calls cannot reach service methods;
- Trace and authentication information are preserved across asynchronous and streaming calls.

### Phase 6: Ecosystem Integrations

**Goal:** Reduce the cost of integrating production applications with different infrastructure systems.

Planned integrations:

- Nacos, Consul, etcd, and other registries;
- Kubernetes Service and Service Mesh;
- Kafka, RocketMQ, and other messaging and event systems;
- Distributed tasks, workflows, and transaction extensions;
- Testcontainers, integration testing, and local multi-service development tools;
- Protocol interoperability with languages other than Java.

Each external system uses an independent adapter module. Third-party clients are not placed directly into the core service modules. An adapter enters the official BOM only after it has a real use case and end-to-end tests.

## Module Plan

The repository and Gradle root project are named `infra-services`. Subprojects and Maven artifacts use the `infra-service-` prefix. Java packages and configuration properties use `infra.service`.

```text
TODAY INFRA Services
├── infra-service-bom
├── infra-service-dependencies
├── infra-service-core
├── infra-service-api
├── infra-service-client
├── infra-service-provider
├── infra-service-discovery
├── infra-service-registration
├── infra-service-codec
├── infra-service-remoting
├── infra-service-remoting-transport-*
├── infra-service-remoting-micrometer
├── infra-service-dynamic-config
├── infra-service-gateway
├── infra-service-starter-client
├── infra-service-starter-provider
├── infra-service-gradle-plugin
└── infra-service-samples
```

Module responsibilities remain explicit:

- `infra-service-api` contains invocation contracts, results, Metadata, and shared encoding contracts;
- `infra-service-client` handles caller-side proxies, requests, and invocation results;
- `infra-service-provider` handles service exposure, method execution, and responses;
- `infra-service-discovery` only locates instances;
- `infra-service-registration` only registers instances and manages their lifecycle;
- `infra-service-remoting` only handles transport protocols, connections, and frames;
- `infra-service-starter-*` only aggregates dependencies for application roles and does not duplicate auto-configuration or business implementations;
- Registry, configuration, gateway, and other third-party integrations use independent adapter modules.

## Application Integration

`infra-service-bom` manages the versions of Services artifacts. The examples below import `infra-service-dependencies` to manage versions for both TODAY Infrastructure and Services.

A service-calling application uses the client Starter:

```groovy
dependencies {
  implementation platform("cn.infra-tech:infra-service-dependencies:$infraServiceVersion")
  implementation "cn.infra-tech:infra-starter-application"
  implementation "cn.infra-tech:infra-service-starter-client"
}
```

A service-providing application uses the provider Starter:

```groovy
dependencies {
  implementation platform("cn.infra-tech:infra-service-dependencies:$infraServiceVersion")
  implementation "cn.infra-tech:infra-starter-application"
  implementation "cn.infra-tech:infra-service-starter-provider"
}
```

Registry and discovery adapters are added according to the deployment environment. Applications can depend on individual `infra-service-*` modules for finer control; Starters provide the standard combinations for common application roles.

## Version Milestones

Milestones are validated by capability, not by module count:

| Milestone | Goal |
| --- | --- |
| Draft | Fix the service invocation, Remoting, Metadata, encoding, and module boundaries while allowing API changes. |
| Alpha | Complete service providers and remote invocation; pass Local and TCP end-to-end tests; make client and provider Starters usable. |
| Beta | Complete service registration, discovery, and lifecycle management, with at least one runnable registry example. |
| RC | Complete instance selection, timeouts, cancellation, graceful shutdown, the error model, and documentation; freeze the initial public contracts. |
| 1.0 | Stabilize the core contracts for invocation, registration, and discovery, with an independent example validating the basic production path. |
| 1.x | Add configuration, gateways, resilience, observability, security, and infrastructure adapters without breaking the core contracts. |

The first stable release commits to the following scope: **service invocation, service providers, service registration, service discovery, and the foundational Remoting runtime**. Configuration management, gateways, circuit breaking, distributed transactions, messaging, and Kubernetes integrations are not prerequisites for the first stable release and will be accepted in their respective later phases.

## Design Principles

- Stabilize the service invocation contracts before expanding service governance;
- Keep service invocation, registration and discovery, Remoting, and third-party adapters in separate modules;
- Provide a reasonable default implementation while allowing transport, discovery, registration, instance selection, and encoding strategies to be replaced;
- Keep configuration, Metadata, logging context, and Trace Context distinct; local attributes are not sent to remote peers implicitly;
- Verify production behavior through service invocation interfaces so module implementations can be replaced;
- Keep core modules independent of a particular registry, gateway, messaging system, or deployment platform;
- Provide runnable end-to-end examples before listing a capability as an official product feature.
