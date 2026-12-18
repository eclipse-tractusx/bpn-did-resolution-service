/*
 * Copyright (c) 2024 Bayerische Motoren Werke Aktiengesellschaft
 * Copyright (c) 2025 Cofinity-X GmbH
 * Copyright (c) 2026 Sopra Steria SE - https://www.soprasteria.de/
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

package org.eclipse.tractusx.bdrs.api.directory.authentication;

import org.eclipse.edc.api.auth.spi.AuthenticationRequestFilter;
import org.eclipse.edc.api.auth.spi.registry.ApiAuthenticationRegistry;
import org.eclipse.edc.http.spi.EdcHttpClient;
import org.eclipse.edc.iam.decentralizedclaims.service.verification.MultiFormatPresentationVerifier;
import org.eclipse.edc.iam.decentralizedclaims.spi.SecureTokenService;
import org.eclipse.edc.iam.did.spi.resolution.DidPublicKeyResolver;
import org.eclipse.edc.iam.verifiablecredentials.VerifiableCredentialValidationServiceImpl;
import org.eclipse.edc.iam.verifiablecredentials.revocation.statuslist2021.StatusList2021RevocationService;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.RevocationServiceRegistry;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.revocation.bitstringstatuslist.BitstringStatusListStatus;
import org.eclipse.edc.iam.verifiablecredentials.spi.model.revocation.statuslist2021.StatusList2021Status;
import org.eclipse.edc.iam.verifiablecredentials.spi.validation.TrustedIssuerRegistry;
import org.eclipse.edc.runtime.metamodel.annotation.Extension;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.runtime.metamodel.annotation.Provider;
import org.eclipse.edc.runtime.metamodel.annotation.Setting;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.spi.types.TypeManager;
import org.eclipse.edc.token.spi.TokenValidationRulesRegistry;
import org.eclipse.edc.token.spi.TokenValidationService;
import org.eclipse.edc.transform.spi.TypeTransformerRegistry;
import org.eclipse.edc.verifiablecredentials.jwt.JwtPresentationVerifier;
import org.eclipse.edc.verifiablecredentials.jwt.Vcdm20JosePresentationVerifier;
import org.eclipse.edc.web.spi.WebService;

import java.time.Clock;
import java.util.Arrays;

import static org.eclipse.edc.spi.constants.CoreConstants.JSON_LD;

/**
 * Registers an authentication service that checks MembershipCredentials.
 */
@Extension(CredentialBasedAuthenticationExtension.EXTENSION_NAME)
public class CredentialBasedAuthenticationExtension implements ServiceExtension {

    public static final String EXTENSION_NAME = "Directory API Authentication Extension";

    private static final long DEFAULT_REVOCATION_CACHE_VALIDITY_MILLIS = 15 * 60 * 1000L;
    private static final String DEFAULT_REVOCATION_MIMETYPE = "application/json";
    private static final String DIRECTORY_CONTEXT = "directory";

    @Setting(key = "edc.iam.credential.revocation.cache.validity", description = "Validity period of cached StatusList2021 credential entries in milliseconds.", defaultValue = DEFAULT_REVOCATION_CACHE_VALIDITY_MILLIS + "")
    private long revocationCacheValidity;
    @Setting(key = "edc.iam.credential.revocation.mimetype", description = "A comma-separated list of accepted content types of the revocation list credential. Only 'application/json' is parsed as JSON.", defaultValue = DEFAULT_REVOCATION_MIMETYPE)
    private String contentTypes;
    @Setting(key = "edc.iam.presentation.binding.required", description = "Rejects VCDM 2.0 presentations that are not bound to an audience ('aud'). If disabled, the audience is only checked when present.", defaultValue = "false")
    private boolean requirePresentationBinding;

    @Inject
    private WebService webService;
    @Inject
    private TypeManager typeManager;
    @Inject
    private EdcHttpClient httpClient;
    @Inject
    private TokenValidationService tokenValidationService;
    @Inject
    private TokenValidationRulesRegistry rulesRegistry;
    @Inject
    private DidPublicKeyResolver didPublicKeyResolver;
    @Inject
    private Clock clock;
    @Inject
    private ApiAuthenticationRegistry registry;
    @Inject
    private RevocationServiceRegistry revocationServiceRegistry;
    @Inject
    private TrustedIssuerRegistry trustedIssuerRegistry;
    @Inject
    private TypeTransformerRegistry typeTransformerRegistry;

    @Override
    public String name() {
        return EXTENSION_NAME;
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        // the DidPublicKeyResolver has a dependency onto the KeyParserRegistry, so that must be created in a separate ext -> KeyParserRegistryExtension
        var jwtVerifier = new JwtPresentationVerifier(typeManager, JSON_LD, tokenValidationService, rulesRegistry, didPublicKeyResolver);
        // VCDM 2.0 presentations secured with JOSE, as IdentityHub 1.0 issues them (enveloped credentials)
        var vcdm20Verifier = new Vcdm20JosePresentationVerifier(context.getMonitor(), tokenValidationService, rulesRegistry, didPublicKeyResolver, requirePresentationBinding);
        var presentationVerifier = new MultiFormatPresentationVerifier(jwtVerifier, vcdm20Verifier);

        var acceptedContentTypes = Arrays.stream(contentTypes.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
        revocationServiceRegistry.addService(StatusList2021Status.TYPE, new StatusList2021RevocationService(typeManager.getMapper(), revocationCacheValidity, acceptedContentTypes, httpClient, tokenValidationService, didPublicKeyResolver));
        // reads VCDM 1.1 and VCDM 2.0 (application/vc+jwt) status list credentials
        var bitstringRevocationService = new Vcdm20BitstringStatusListRevocationService(typeManager.getMapper(), revocationCacheValidity,
                acceptedContentTypes, httpClient, tokenValidationService, didPublicKeyResolver, clock);
        revocationServiceRegistry.addService(BitstringStatusListStatus.TYPE, bitstringRevocationService);
        var validationService = new VerifiableCredentialValidationServiceImpl(presentationVerifier, trustedIssuerRegistry, revocationServiceRegistry, clock, typeManager.getMapper());

        var authService = new CredentialBasedAuthenticationService(context.getMonitor(), typeManager.getMapper(), validationService, typeTransformerRegistry);
        registry.register(DIRECTORY_CONTEXT, authService);
        webService.registerResource(DIRECTORY_CONTEXT, new AuthenticationRequestFilter(registry, DIRECTORY_CONTEXT));
    }

    @Provider
    public SecureTokenService secureTokenService() {
        return (map, s, scope) -> null; // not really needed but requested by the runtime because of some tangles into trusted-issuer-core
    }

}
