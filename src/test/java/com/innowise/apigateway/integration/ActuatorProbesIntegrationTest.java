package com.innowise.apigateway.integration;

import com.innowise.apigateway.TestTokens;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.LivenessState;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;

/**
 * Tests the probes of Kubernetes on the whole Gateway: the two paths answer without a token and
 * without details, they tell a failing application from a healthy one, nothing else of Actuator
 * is reachable, and the Gateway never forwards the paths to a service.
 *
 * <p>The application state is shared by all tests of the context, so every test puts it back in
 * {@link #acceptTrafficAgain()}. The state is changed with the same event that the application
 * itself publishes, which is what the probes read.
 */
class ActuatorProbesIntegrationTest extends AbstractIntegrationTest {

  private static final String LIVENESS = "/actuator/health/liveness";
  private static final String READINESS = "/actuator/health/readiness";

  @Autowired
  private ApplicationContext context;

  /** The state belongs to the shared context: a test must never leave it broken. */
  @AfterEach
  void acceptTrafficAgain() {
    AvailabilityChangeEvent.publish(context, ReadinessState.ACCEPTING_TRAFFIC);
    AvailabilityChangeEvent.publish(context, LivenessState.CORRECT);
  }

  @ParameterizedTest
  @ValueSource(strings = {LIVENESS, READINESS})
  void aProbeAnswersUpWithoutATokenAndWithoutDetails(String path) {
    webTestClient.get().uri(path).exchange()
        .expectStatus().isOk()
        .expectBody()
        .jsonPath("$.status").isEqualTo("UP")
        .jsonPath("$.components").doesNotExist()
        .jsonPath("$.details").doesNotExist()
        .jsonPath("$.groups").doesNotExist();
  }

  @Test
  void readinessRefusesTrafficWhileLivenessStaysUp() {
    AvailabilityChangeEvent.publish(context, ReadinessState.REFUSING_TRAFFIC);

    webTestClient.get().uri(READINESS).exchange()
        .expectStatus().isEqualTo(503)
        .expectBody().jsonPath("$.status").isEqualTo("OUT_OF_SERVICE");
    webTestClient.get().uri(LIVENESS).exchange()
        .expectStatus().isOk()
        .expectBody().jsonPath("$.status").isEqualTo("UP");
  }

  @Test
  void aBrokenApplicationFailsLivenessWhileReadinessIsNotAffected() {
    AvailabilityChangeEvent.publish(context, LivenessState.BROKEN);

    webTestClient.get().uri(LIVENESS).exchange()
        .expectStatus().isEqualTo(503)
        .expectBody().jsonPath("$.status").isEqualTo("DOWN");
    webTestClient.get().uri(READINESS).exchange()
        .expectStatus().isOk()
        .expectBody().jsonPath("$.status").isEqualTo("UP");
  }

  /**
   * Anonymous callers get the 401 of the closed chain, authenticated ones the 403: the same as
   * for any unknown path.
   */
  @ParameterizedTest
  @ValueSource(strings = {"/actuator", "/actuator/health", "/actuator/health/db",
      "/actuator/info", "/actuator/env", "/actuator/metrics", "/actuator/gateway/routes",
      "/actuator/heapdump"})
  void everyOtherPathOfActuatorIsClosed(String path) {
    webTestClient.get().uri(path).exchange()
        .expectStatus().isUnauthorized()
        .expectBody().jsonPath("$.detail").isEqualTo("Authentication is required");
    webTestClient.get().uri(path)
        .header(HttpHeaders.AUTHORIZATION,
            String.format("Bearer %s", TestTokens.admin().build()))
        .exchange()
        .expectStatus().isForbidden()
        .expectBody().jsonPath("$.detail").isEqualTo("Access is denied");
  }

  @ParameterizedTest
  @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
  void onlyGetIsOpenOnTheProbePaths(String method) {
    for (String path : new String[] {LIVENESS, READINESS}) {
      webTestClient.method(HttpMethod.valueOf(method)).uri(path).exchange()
          .expectStatus().isUnauthorized()
          .expectBody().jsonPath("$.detail").isEqualTo("Authentication is required");
    }
  }
}
