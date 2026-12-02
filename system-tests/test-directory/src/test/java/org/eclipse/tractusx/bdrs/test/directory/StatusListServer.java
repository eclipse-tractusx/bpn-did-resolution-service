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

import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.GZIPOutputStream;

import static org.eclipse.edc.util.io.Ports.getFreePort;

/**
 * Serves a status list credential for end-to-end tests of the revocation check.
 */
public class StatusListServer {

    private static final String STATUS_LIST_PATH = "/status-list";
    private static final int STATUS_LIST_SIZE_BYTES = 16 * 1024;

    private final int port = getFreePort();
    private final List<String> receivedAcceptHeaders = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private volatile String body;
    private volatile String contentType;

    private static String encodedList(int... setIndices) {
        var bits = new byte[STATUS_LIST_SIZE_BYTES];
        for (var index : setIndices) {
            bits[index / 8] |= (byte) (0x80 >>> (index % 8));
        }
        try (var out = new ByteArrayOutputStream(); var gzip = new GZIPOutputStream(out)) {
            gzip.write(bits);
            gzip.finish();
            return Base64.getEncoder().encodeToString(out.toByteArray());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static String statusListCredential(String issuer, String statusListUrl, int... revokedIndices) {
        return TestData.STATUS_LIST_2021_CREDENTIAL.formatted(statusListUrl, issuer, encodedList(revokedIndices));
    }

    public void start() {
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", port), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext(STATUS_LIST_PATH, exchange -> {
            receivedAcceptHeaders.add(exchange.getRequestHeaders().getFirst("Accept"));
            var bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.sendResponseHeaders(200, bytes.length);
            try (var os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    public void respondWith(String contentType, String body) {
        this.contentType = contentType;
        this.body = body;
        receivedAcceptHeaders.clear();
    }

    public String statusListUrl() {
        return "http://localhost:" + port + STATUS_LIST_PATH;
    }

    public List<String> receivedAcceptHeaders() {
        return List.copyOf(receivedAcceptHeaders);
    }
}
