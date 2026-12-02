/*
 * Copyright (c) 2024 Bayerische Motoren Werke Aktiengesellschaft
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

public class TestData {
    public static final String MEMBERSHIP_CREDENTIAL = """
            {
              "@context": [
                "https://www.w3.org/2018/credentials/v1",
                "https://w3id.org/catenax/credentials/v1.0.0"
              ],
              "id": "1f36af58-0fc0-4b24-9b1c-e37d59668089",
              "type": [
                "VerifiableCredential",
                "MembershipCredential"
              ],
              "issuer": "did:web:com.example.issuer",
              "issuanceDate": "2021-06-16T18:56:59Z",
              "expirationDate": "2099-06-16T18:56:59Z",
              "credentialSubject": {
                "id": "%s",
                "holderIdentifier": "BPNL000000001"
              }
            }
            """;

    public static final String MEMBERSHIP_CREDENTIAL_WITH_STATUS = """
            {
              "@context": [
                "https://www.w3.org/2018/credentials/v1",
                "https://w3id.org/catenax/credentials/v1.0.0"
              ],
              "id": "5b4cbb4c-1e43-4a3e-9d3a-9a8e2f2d6a11",
              "type": [
                "VerifiableCredential",
                "MembershipCredential"
              ],
              "issuer": "%s",
              "issuanceDate": "2021-06-16T18:56:59Z",
              "expirationDate": "2099-06-16T18:56:59Z",
              "credentialSubject": {
                "id": "%s",
                "holderIdentifier": "BPNL000000001"
              },
              "credentialStatus": {
                "id": "%3$s#1",
                "type": "StatusList2021Entry",
                "statusPurpose": "revocation",
                "statusListIndex": "1",
                "statusListCredential": "%3$s"
              }
            }
            """;

    public static final String STATUS_LIST_2021_CREDENTIAL = """
            {
              "@context": [
                "https://www.w3.org/2018/credentials/v1",
                "https://w3id.org/vc/status-list/2021/v1"
              ],
              "id": "%1$s",
              "type": [
                "VerifiableCredential",
                "StatusList2021Credential"
              ],
              "issuer": "%2$s",
              "issuanceDate": "2021-04-05T14:27:40Z",
              "credentialSubject": {
                "id": "%1$s#list",
                "type": "StatusList2021",
                "statusPurpose": "revocation",
                "encodedList": "%3$s"
              }
            }
            """;

    public static final String SOME_OTHER_CREDENTIAL = """
            {
              "@context": [
                "https://www.w3.org/2018/credentials/v1",
                "https://w3id.org/catenax/credentials/v1.0.0"
              ],
              "id": "1f36af58-0fc0-4b24-9b1c-e37d59668089",
              "type": [
                "VerifiableCredential",
                "SomeOtherCredential"
              ],
              "issuer": "did:web:com.example.issuer",
              "issuanceDate": "2021-06-16T18:56:59Z",
              "expirationDate": "2099-06-16T18:56:59Z",
              "credentialSubject": {
                "id": "%s",
                "holderIdentifier": "BPNL000000001"
              }
            }
            """;

    public static final String VP_CONTENT_EXAMPLE = """
                        {
                            "@context": [
                              "https://www.w3.org/2018/credentials/v1",
                              "https://www.w3.org/2018/credentials/examples/v1"
                            ],
                            "id": "https://exapmle.com/test-vp",
                            "holder": "%s",
                            "type": [
                              "VerifiablePresentation"
                            ],
                            "verifiableCredential": [
                              %s
                            ]
                        }
            """;
}
