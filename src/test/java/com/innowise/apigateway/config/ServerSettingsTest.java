package com.innowise.apigateway.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.core.io.ClassPathResource;

/**
 * Pins the handling of forwarded headers in {@code application.yml}, without starting Spring.
 *
 * <p>Without an explicit value Spring Boot uses the native handling of these headers when it
 * detects Kubernetes (an environment variable that exists only in a pod), so no test on a
 * developer machine would ever see the difference. With the native handling a client that sends
 * {@code X-Forwarded-Host: evil.example} makes the server take that host for the request before
 * the removal filter runs, and the services then build links to it. The Postman collection checks
 * the behavior end to end against the cluster.
 */
class ServerSettingsTest {

  @Test
  void theGatewayNeverAppliesTheForwardedHeadersOfAClient() {
    MutablePropertySources sources = new MutablePropertySources();
    for (PropertySource<?> source : loadApplicationYaml()) {
      sources.addLast(source);
    }

    String strategy = new PropertySourcesPropertyResolver(sources)
        .getProperty("server.forward-headers-strategy");

    assertEquals("none", strategy);
  }

  private static List<PropertySource<?>> loadApplicationYaml() {
    try {
      return new YamlPropertySourceLoader().load("application.yml",
          new ClassPathResource("application.yml"));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
