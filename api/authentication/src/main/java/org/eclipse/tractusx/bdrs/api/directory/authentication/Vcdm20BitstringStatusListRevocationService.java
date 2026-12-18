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

import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.Request;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.iam.did.spi.resolution.DidPublicKeyResolver;
import org.eclipse.edc.iam.verifiablecredentials.revocation.bitstring.BitstringStatusListRevocationService;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.revocation.bitstringstatuslist.BitstringStatusListCredential;
import org.eclipse.edc.spi.result.Result;
import org.eclipse.edc.token.spi.TokenValidationService;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bitstring status list revocation check that also reads status list credentials of the VC Data Model 2.0.
 * <p>
 * A VCDM 2.0 status list credential secured with JOSE ({@code application/vc+jwt}, as IssuerService 1.0 serves it)
 * carries the credential as the JWT claim set, without the {@code vc} claim of a VCDM 1.1 JWT. The EDC 0.18 base
 * service only reads the {@code vc} claim, gets no credential and fails with a NullPointerException. This service
 * takes the {@code vc} claim when present and the whole claim set otherwise, as EDC 1.0 does; everything else
 * (index, status purpose, bit check) stays with the base service.
 */
public class Vcdm20BitstringStatusListRevocationService extends BitstringStatusListRevocationService {

    private static final String VC_CLAIM = "vc";
    private static final String JSON = "application/json";

    private final ObjectMapper objectMapper;
    private final long cacheValidity;
    private final Collection<String> acceptedContentTypes;
    private final EdcHttpClient httpClient;
    private final TokenValidationService tokenValidationService;
    private final DidPublicKeyResolver didPublicKeyResolver;
    private final Clock clock;
    private final Map<String, CachedCredential> cache = new ConcurrentHashMap<>();

    public Vcdm20BitstringStatusListRevocationService(ObjectMapper objectMapper, long cacheValidity, Collection<String> acceptedContentTypes,
                                                      EdcHttpClient httpClient, TokenValidationService tokenValidationService,
                                                      DidPublicKeyResolver didPublicKeyResolver, Clock clock) {
        super(objectMapper, cacheValidity, acceptedContentTypes, httpClient, tokenValidationService, didPublicKeyResolver);
        this.objectMapper = objectMapper;
        this.cacheValidity = cacheValidity;
        this.acceptedContentTypes = acceptedContentTypes;
        this.httpClient = httpClient;
        this.tokenValidationService = tokenValidationService;
        this.didPublicKeyResolver = didPublicKeyResolver;
        this.clock = clock;
    }

    @Override
    protected Result<BitstringStatusListCredential> getCredential(String credentialUrl) {
        var now = clock.instant();
        var cached = cache.get(credentialUrl);
        if (cached != null && cached.isValidAt(now)) {
            return Result.success(cached.credential());
        }
        try {
            var credential = download(credentialUrl);
            if (credential == null) {
                cache.remove(credentialUrl);
                return Result.failure("Status list credential '%s' could not be read".formatted(credentialUrl));
            }
            cache.put(credentialUrl, new CachedCredential(credential, now.plusMillis(cacheValidity)));
            return Result.success(credential);
        } catch (IllegalArgumentException | IOException e) {
            cache.remove(credentialUrl);
            return Result.failure("Status list credential '%s' could not be read: %s".formatted(credentialUrl, e.getMessage()));
        }
    }

    private BitstringStatusListCredential download(String credentialUrl) throws IOException {
        var request = new Request.Builder()
                .url(credentialUrl)
                .header("Accept", String.join(",", acceptedContentTypes))
                .get()
                .build();
        try (var response = httpClient.execute(request)) {
            if (!response.isSuccessful()) {
                throw new IllegalArgumentException("HTTP %d %s".formatted(response.code(), response.message()));
            }
            var body = response.body();
            if (body == null) {
                throw new IllegalArgumentException("empty response");
            }
            var contentType = Optional.ofNullable(response.header("Content-Type")).orElse("");
            if (contentType.startsWith(JSON)) {
                return objectMapper.readValue(body.byteStream(), BitstringStatusListCredential.class);
            }
            var validation = tokenValidationService.validate(body.string(), didPublicKeyResolver, List.of());
            if (validation.failed()) {
                throw new IllegalArgumentException("Validation of status list credential JWT failed: " + validation.getFailureDetail());
            }
            var claims = validation.getContent();
            // VCDM 1.1 JWT: the credential is the 'vc' claim; VCDM 2.0 JOSE: the credential is the claim set
            var credential = Optional.ofNullable(claims.getClaim(VC_CLAIM)).orElseGet(claims::getClaims);
            return objectMapper.convertValue(credential, BitstringStatusListCredential.class);
        }
    }

    private record CachedCredential(BitstringStatusListCredential credential, Instant cachedUntil) {
        boolean isValidAt(Instant now) {
            var expires = credential.getExpirationDate();
            return now.isBefore(cachedUntil) && (expires == null || now.isBefore(expires));
        }
    }
}
