/*
 * Copyright (c) 2026 Cofinity-X GmbH
 *
 * See the NOTICE file(s) distributed with this work for additional
 * information regarding copyright ownership.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Apache License, Version 2.0 which is available at
 * https://www.apache.org/licenses/LICENSE-2.0.
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations
 * under the License.
 *
 * SPDX-License-Identifier: Apache-2.0 AND CC0-1.0
 * Assisted-by: GitHub Copilot (Claude-Opus-5.5)
 */

package org.eclipse.tractusx.bdrs.test.directory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import io.restassured.response.ValidatableResponse;
import io.restassured.specification.RequestSpecification;
import org.eclipse.edc.iam.did.spi.document.DidDocument;
import org.eclipse.edc.iam.did.spi.document.VerificationMethod;
import org.eclipse.edc.iam.did.spi.resolution.DidResolver;
import org.eclipse.edc.iam.did.spi.resolution.DidResolverRegistry;
import org.eclipse.edc.junit.annotations.EndToEndTest;
import org.eclipse.edc.junit.extensions.EmbeddedRuntime;
import org.eclipse.edc.junit.extensions.RuntimeExtension;
import org.eclipse.edc.junit.extensions.RuntimePerMethodExtension;
import org.eclipse.edc.spi.result.Result;
import org.eclipse.edc.spi.system.configuration.ConfigFactory;
import org.eclipse.edc.verifiablecredentials.jwt.JwtCreationUtils;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static io.restassured.RestAssured.config;
import static io.restassured.RestAssured.given;
import static io.restassured.config.DecoderConfig.ContentDecoder.DEFLATE;
import static io.restassured.config.DecoderConfig.decoderConfig;
import static io.restassured.http.ContentType.JSON;
import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.edc.spi.result.Result.success;
import static org.eclipse.edc.util.io.Ports.getFreePort;
import static org.eclipse.tractusx.bdrs.test.directory.TestData.VP_CONTENT_EXAMPLE;

/**
 * Performs end-to-end testing of the BPN Directory with status list credentials served as JWT.
 */
@EndToEndTest
public class JwtStatusListEndToEndTest {
    private static final URI API_ENDPOINT = URI.create("http://localhost:" + getFreePort() + "/api");
    private static final URI MANAGEMENT_ENDPOINT = URI.create("http://localhost:" + getFreePort() + "/management/v1");
    private static final URI DIRECTORY_ENDPOINT = URI.create("http://localhost:" + getFreePort() + "/directory/v1");
    private static final String BPN_DIRECTORY = "bpn-directory";
    private static final String JWT_MIMETYPE = "application/vc+jwt";

    private static final String AUTH_KEY = "1234";
    private static final String BPN1 = "BPN12345";
    private static final String DID1 = "did:web:localhost/foo";

    @RegisterExtension
    protected static RuntimeExtension runtime = new RuntimePerMethodExtension(
            new EmbeddedRuntime("BDRS Server", ":runtimes:bdrs-server-memory")
                    .configurationProvider(() -> ConfigFactory.fromMap(Map.ofEntries(
                            Map.entry("web.http.port", String.valueOf(API_ENDPOINT.getPort())),
                            Map.entry("web.http.management.port", String.valueOf(MANAGEMENT_ENDPOINT.getPort())),
                            Map.entry("web.http.management.path", String.valueOf(MANAGEMENT_ENDPOINT.getPath())),
                            Map.entry("web.http.directory.port", String.valueOf(DIRECTORY_ENDPOINT.getPort())),
                            Map.entry("web.http.directory.path", String.valueOf(DIRECTORY_ENDPOINT.getPath())),
                            Map.entry("edc.participant.did", "any"),
                            Map.entry("edc.iam.trustedissuer.test.id", "did:web:some-issuer"),
                            Map.entry("edc.iam.credential.revocation.mimetype", JWT_MIMETYPE),
                            Map.entry("web.http.management.auth.key.alias", AUTH_KEY),
                            Map.entry("web.http.management.auth.type", "tokenbased"),
                            Map.entry("web.http.management.auth.key", AUTH_KEY)))
                    )
    );

    private static final StatusListServer STATUS_LIST_SERVER = new StatusListServer();

    private final String issuerId = "did:web:some-issuer";
    private final String holderId = "did:web:bdrs-client";
    private ECKey vcIssuerKey;
    private ECKey vpHolderKey;
    private ObjectMapper mapper;

    @BeforeAll
    static void startStatusListServer() {
        STATUS_LIST_SERVER.start();
    }

    @AfterAll
    static void stopStatusListServer() {
        STATUS_LIST_SERVER.stop();
    }

    @BeforeEach
    void setUp() throws JOSEException {
        mapper = new ObjectMapper();
        vcIssuerKey = new ECKeyGenerator(Curve.P_256).keyID(issuerId + "#key-1").generate();
        vpHolderKey = new ECKeyGenerator(Curve.P_256).keyID(holderId + "#key-1").generate();
    }

    @DisplayName("Accept a MembershipCredential whose status list credential is served as signed JWT")
    @Test
    void getDirectory_statusListAsJwt_notRevoked() {
        registerDids();
        var statusListUrl = STATUS_LIST_SERVER.statusListUrl();
        STATUS_LIST_SERVER.respondWith(JWT_MIMETYPE, signedStatusList(statusListUrl));

        seedServer();
        getBpnDirectory(apiRequest().header("Authorization", "Bearer " + presentationWithStatus(statusListUrl)))
                .statusCode(200);

        assertThat(STATUS_LIST_SERVER.receivedAcceptHeaders()).isNotEmpty().allMatch(JWT_MIMETYPE::equals);
    }

    @DisplayName("Reject a revoked MembershipCredential whose status list credential is served as signed JWT")
    @Test
    void getDirectory_statusListAsJwt_revoked() {
        registerDids();
        var statusListUrl = STATUS_LIST_SERVER.statusListUrl();
        STATUS_LIST_SERVER.respondWith(JWT_MIMETYPE, signedStatusList(statusListUrl, 1));

        seedServer();
        getBpnDirectory(apiRequest().header("Authorization", "Bearer " + presentationWithStatus(statusListUrl)))
                .statusCode(401);

        assertThat(STATUS_LIST_SERVER.receivedAcceptHeaders()).isNotEmpty();
    }

    @DisplayName("Reject a MembershipCredential whose status list credential is served as plain JSON when a JWT is expected")
    @Test
    void getDirectory_statusListAsJson_rejectedWhenJwtExpected() {
        registerDids();
        var statusListUrl = STATUS_LIST_SERVER.statusListUrl();
        STATUS_LIST_SERVER.respondWith("application/json", StatusListServer.statusListCredential(issuerId, statusListUrl));

        seedServer();
        getBpnDirectory(apiRequest().header("Authorization", "Bearer " + presentationWithStatus(statusListUrl)))
                .statusCode(401);

        assertThat(STATUS_LIST_SERVER.receivedAcceptHeaders()).isNotEmpty();
    }

    private String signedStatusList(String statusListUrl, int... revokedIndices) {
        var credential = asMap(StatusListServer.statusListCredential(issuerId, statusListUrl, revokedIndices));
        return JwtCreationUtils.createJwt(vcIssuerKey, issuerId, statusListUrl, null, Map.of("vc", credential));
    }

    private String presentationWithStatus(String statusListUrl) {
        var vcJwt = JwtCreationUtils.createJwt(vcIssuerKey, issuerId, "degreeSub", holderId,
                Map.of("vc", asMap(TestData.MEMBERSHIP_CREDENTIAL_WITH_STATUS.formatted(issuerId, holderId, statusListUrl))));
        return JwtCreationUtils.createJwt(vpHolderKey, holderId, null, "bdrs-server-audience",
                Map.of("vp", asMap(VP_CONTENT_EXAMPLE.formatted(holderId, "\"" + vcJwt + "\""))));
    }

    private void registerDids() {
        runtime.getService(DidResolverRegistry.class)
                .register(new DidResolver() {
                    @Override
                    public @NotNull String getMethod() {
                        return "web";
                    }

                    @Override
                    public @NotNull Result<DidDocument> resolve(String s) {
                        return Stream.of(vcIssuerKey, vpHolderKey).filter(key -> key.getKeyID().startsWith(s))
                                .findFirst()
                                .map(key -> success(createDidDocument(key.toPublicJWK(), s)))
                                .orElseGet(() -> Result.failure("No such did"));
                    }
                });
    }

    private DidDocument createDidDocument(ECKey publickey, String did) {
        return DidDocument.Builder.newInstance()
                .verificationMethod(List.of(VerificationMethod.Builder.newInstance()
                        .id(publickey.getKeyID())
                        .publicKeyJwk(publickey.toJSONObject())
                        .type("JsonWebKey2020")
                        .build()))
                .id(did)
                .build();
    }

    private void seedServer() {
        given().baseUri(MANAGEMENT_ENDPOINT.toString())
                .headers(Map.of("x-api-key", AUTH_KEY))
                .contentType(JSON)
                .body(Map.of("bpn", BPN1, "did", DID1))
                .when()
                .post(BPN_DIRECTORY)
                .then()
                .statusCode(204);
    }

    private ValidatableResponse getBpnDirectory(RequestSpecification spec) {
        return spec.config(config().decoderConfig(decoderConfig().contentDecoders(DEFLATE)))
                .when()
                .get(BPN_DIRECTORY)
                .then();
    }

    private RequestSpecification apiRequest() {
        return given().baseUri(DIRECTORY_ENDPOINT.toString())
                .headers(Map.of());
    }

    private Map<String, Object> asMap(String rawContent) {
        try {
            return mapper.readValue(rawContent, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            throw new RuntimeException(e);
        }
    }
}
