package com.pgsa.trailers.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pgsa.trailers.service.routing.Coordinates;
import com.pgsa.trailers.service.routing.RoutingResult;
import com.pgsa.trailers.service.routing.providers.ORSRoutingProvider;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class ORSRoutingProviderTest {
    @Test
    void callsHeigitGeoJsonEndpointAndParsesDistanceAndDuration() {
        RestTemplate rest = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.createServer(rest);
        ORSRoutingProvider provider = new ORSRoutingProvider(rest, new ObjectMapper());
        ReflectionTestUtils.setField(provider, "apiKey", "test-key");
        ReflectionTestUtils.setField(provider, "apiUrl", "https://api.heigit.org/openrouteservice");
        server.expect(once(), requestTo("https://api.heigit.org/openrouteservice/v2/directions/driving-car/geojson"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "test-key"))
                .andExpect(content().json("{\"coordinates\":[[28.0,-26.2],[31.0,-29.8]]}"))
                .andRespond(withSuccess("""
                        {"features":[{"properties":{"segments":[{"distance":125000,"duration":7200}]},
                        "geometry":{"type":"LineString","coordinates":[]}}]}
                        """, MediaType.APPLICATION_JSON));

        RoutingResult result = provider.calculate(new Coordinates(-26.2, 28.0),
                new Coordinates(-29.8, 31.0), "TRUCK", Map.of());
        assertEquals(125.0, result.getDistanceKm().doubleValue());
        assertEquals(2.0, result.getDurationHours().doubleValue());
        server.verify();
    }
}
