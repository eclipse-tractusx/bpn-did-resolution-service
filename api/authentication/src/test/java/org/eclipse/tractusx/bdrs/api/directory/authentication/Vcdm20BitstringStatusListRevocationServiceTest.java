/*
 * Copyright (c) 2026 Sopra Steria SE - https://www.soprasteria.de/
 * Copyright (c) 2026 Contributors to the Eclipse Foundation
 *
 * Author: Matthias Buchhorn-Roth <matthias.buchhorn@sopra.com>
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
 * SPDX-License-Identifier: Apache-2.0
 */

package org.eclipse.tractusx.bdrs.api.directory.authentication;

import okhttp3.MediaType;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.iam.did.spi.resolution.DidPublicKeyResolver;
import org.eclipse.edc.json.JacksonTypeManager;
import org.eclipse.edc.spi.iam.ClaimToken;
import org.eclipse.edc.spi.result.Result;
import org.eclipse.edc.token.spi.TokenValidationService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class Vcdm20BitstringStatusListRevocationServiceTest {

    private static final String URL = "http://issuer/statuslist/1";
    private static final String ENCODED_LIST = "H4sIAAAAAAAAA-3BMQEAAADCoPVPbQwfoAAAAAAAAAAAAAAAAAAAAIC3AYbSVKsAQAAA";

    private final EdcHttpClient httpClient = mock();
    private final TokenValidationService tokenValidationService = mock();
    private final DidPublicKeyResolver resolver = mock();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC);
    private final Vcdm20BitstringStatusListRevocationService service = new Vcdm20BitstringStatusListRevocationService(
            new JacksonTypeManager().getMapper(), 60_000, List.of("*/*"), httpClient, tokenValidationService, resolver, clock);

    @Test
    void getCredential_vcdm20Jose_readsTheClaimSet() throws Exception {
        when(httpClient.execute(any(Request.class))).thenAnswer(i -> response(i.getArgument(0), "application/vc+jwt", "header.payload.signature"));
        when(tokenValidationService.validate(eq("header.payload.signature"), eq(resolver), anyList()))
                .thenReturn(Result.success(ClaimToken.Builder.newInstance().claims(statusListCredential()).build()));

        var result = service.getCredential(URL);

        assertThat(result.succeeded()).isTrue();
        assertThat(result.getContent().statusPurpose()).isEqualTo("revocation");
        assertThat(result.getContent().encodedList()).isEqualTo(ENCODED_LIST);
    }

    @Test
    void getCredential_vcdm11Jwt_readsTheVcClaim() throws Exception {
        when(httpClient.execute(any(Request.class))).thenAnswer(i -> response(i.getArgument(0), "application/jwt", "header.payload.signature"));
        when(tokenValidationService.validate(eq("header.payload.signature"), eq(resolver), anyList()))
                .thenReturn(Result.success(ClaimToken.Builder.newInstance().claim("vc", statusListCredential()).claim("iss", "did:web:issuer").build()));

        var result = service.getCredential(URL);

        assertThat(result.succeeded()).isTrue();
        assertThat(result.getContent().statusPurpose()).isEqualTo("revocation");
    }

    @Test
    void getCredential_isCached() throws Exception {
        when(httpClient.execute(any(Request.class))).thenAnswer(i -> response(i.getArgument(0), "application/vc+jwt", "header.payload.signature"));
        when(tokenValidationService.validate(eq("header.payload.signature"), eq(resolver), anyList()))
                .thenReturn(Result.success(ClaimToken.Builder.newInstance().claims(statusListCredential()).build()));

        service.getCredential(URL);
        service.getCredential(URL);

        verify(httpClient, times(1)).execute(any(Request.class));
    }

    @Test
    void getCredential_invalidJwt_fails() throws Exception {
        when(httpClient.execute(any(Request.class))).thenAnswer(i -> response(i.getArgument(0), "application/vc+jwt", "forged"));
        when(tokenValidationService.validate(eq("forged"), eq(resolver), anyList())).thenReturn(Result.failure("bad signature"));

        var result = service.getCredential(URL);

        assertThat(result.failed()).isTrue();
        assertThat(result.getFailureDetail()).contains("bad signature");
    }

    @Test
    void getCredential_httpError_fails() throws Exception {
        when(httpClient.execute(any(Request.class))).thenAnswer(i -> new Response.Builder().request(i.getArgument(0)).protocol(Protocol.HTTP_1_1)
                .code(404).message("Not Found").body(ResponseBody.create("", MediaType.get("text/plain"))).build());

        assertThat(service.getCredential(URL).failed()).isTrue();
    }

    private static Map<String, Object> statusListCredential() {
        return Map.of(
                "@context", List.of("https://www.w3.org/ns/credentials/v2"),
                "id", "http://issuer/statuslist/1",
                "type", List.of("VerifiableCredential", "BitstringStatusListCredential"),
                "issuer", "did:web:issuer",
                "validFrom", "2026-11-01T00:00:00Z",
                "credentialSubject", List.of(Map.of(
                        "id", "http://issuer/statuslist/1#list",
                        "type", "BitstringStatusList",
                        "statusPurpose", "revocation",
                        "encodedList", ENCODED_LIST)));
    }

    private static Response response(Request request, String contentType, String body) {
        return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .header("Content-Type", contentType)
                .body(ResponseBody.create(body, MediaType.get(contentType))).build();
    }
}
