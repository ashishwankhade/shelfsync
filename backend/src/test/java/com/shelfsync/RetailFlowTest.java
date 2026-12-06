package com.shelfsync;

import static org.junit.jupiter.api.Assertions.*;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.web.context.SecurityContextRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@EnabledIfEnvironmentVariable(named="DATABASE_URL", matches=".+")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
    "server.servlet.session.cookie.secure=false", "shelfsync.provisioning-key=integration-test-provision-key-12345",
    "shelfsync.google.client-id=test.apps.googleusercontent.com", "shelfsync.google.client-secret=test-placeholder"
})
class RetailFlowTest {
    @LocalServerPort int port;
    @Autowired JsonMapper json;
    @Autowired IdentityService identity;
    @Autowired RetailData data;
    @Autowired GoogleSignIn google;
    @Autowired SecurityContextRepository contexts;

    @Test
    void checkoutReturnAndCloseAreConsistent() {
        var owner = register();
        var clerk = new Client();
        String branch = createBranch(owner.client(), "MAIN");
        String otherBranch = createBranch(owner.client(), "SECOND");
        var actor = new RetailData.Actor(owner.id(), owner.business(), "OWNER");
        String email = UUID.randomUUID() + "@example.test";
        var invitation = identity.invite(actor, email, "Cashier", IdentityService.Role.CASHIER,
            List.of(UUID.fromString(branch)));
        clerk.request("POST", "/auth/accept", """
            {"token":"%s","password":"integration password 123"}
            """.formatted(invitation.token()), null, 204);
        clerk.login(email);
        clerk.request("GET", "/branches/" + otherBranch + "/stock", null, null, 404);
        register().client().request("GET", "/branches/" + branch + "/sales", null, null, 404);

        String product = owner.client().request("POST", "/products",
            """
            {"sku":"TEA","barcode":"0123456789012","name":"Tea","price":9.99,"active":true}
            """, null, 200).get("id").asText();
        String root = "/branches/" + branch;
        owner.client().request("POST", root + "/stock/movements", """
            {"productId":"%s","type":"OPENING","delta":3,"reason":"Pilot count"}
            """.formatted(product), null, 200);
        String shift = clerk.request("POST", root + "/shifts", "{\"opening\":100}", null, 200).get("shift").get("id").asText();
        String input = """
            {"shiftId":"%s","lines":[{"productId":"%s","quantity":3,"expectedPrice":9.99}],
             "discount":{"type":"FIXED","value":1.00},"method":"CASH","tendered":30}
            """.formatted(shift, product);
        String customer = clerk.request("POST", "/customers", """
            {"name":"Test customer","active":true}
            """, null, 200).get("id").asText();
        input = input.replace("\"method\"", "\"customerId\":\"" + customer + "\",\"method\"");
        clerk.request("POST", root + "/sales", input.replace("1.00", "10.00"), "discount-denied", 403);
        String key = UUID.randomUUID().toString();
        JsonNode sale = clerk.request("POST", root + "/sales", input, key, 200);
        assertEquals(sale, clerk.request("POST", root + "/sales", input, key, 200));
        clerk.request("POST", root + "/sales", input, UUID.randomUUID().toString(), 409);
        String id = sale.get("sale").get("id").asText();
        String line = sale.get("lines").get(0).get("id").asText();
        assertEquals(id, owner.client().request("GET", "/customers/" + customer + "/sales",
            null, null, 200).get(0).get("id").asText());
        assertEquals(1, clerk.request("GET", root + "/sales?receipt=" + sale.get("sale").get("receipt").asLong(),
            null, null, 200).size());
        assertEquals(0, clerk.request("GET", root + "/stock", null, null, 200).get(0).get("quantity").asInt());
        assertTrue(clerk.raw("GET", root + "/sales/" + id + "/receipt", null, null).body().contains("28.97"));

        String request = """
            {"lines":[{"lineId":"%s","quantity":1,"restock":true}],"shiftId":"%s","reason":"Unopened"}
            """.formatted(line, shift);
        String endpoint = root + "/sales/" + id + "/returns";
        clerk.request("POST", endpoint, request, "not-authorized", 403);
        JsonNode refund = owner.client().request("POST", endpoint, request, "return-one", 200);
        assertEquals(refund, owner.client().request("POST", endpoint, request, "return-one", 200));
        assertEquals(9.66, refund.get("return").get("total").asDouble(), 0.001);
        assertEquals(1, clerk.request("GET", root + "/stock", null, null, 200).get(0).get("quantity").asInt());

        String competingRequest = request.replace("\"quantity\":1", "\"quantity\":2").replace("true", "false");
        var a = CompletableFuture.supplyAsync(() -> owner.client().raw("POST", endpoint, competingRequest, "return-two"));
        var b = CompletableFuture.supplyAsync(() -> owner.client().raw("POST", endpoint, competingRequest, "return-three"));
        assertEquals(List.of(200, 409), List.of(a.join().statusCode(), b.join().statusCode()).stream().sorted().toList());
        var report = owner.client().request("GET", "/reports/sales?branch=" + branch
            + "&from=" + LocalDate.now(java.time.ZoneOffset.UTC) + "&to=" + LocalDate.now(java.time.ZoneOffset.UTC), null, null, 200);
        assertEquals(0, report.get(0).get("net_sales").asDouble(), 0.001);
        var close = clerk.request("POST", root + "/shifts/" + shift + "/close", "{\"counted\":99}", null, 200);
        assertEquals(-1, close.get("shift").get("difference").asDouble(), 0.001);

        owner.client().request("PUT", "/products/" + product,
            "{\"sku\":\"TEA\",\"name\":\"Changed\",\"price\":12.00,\"active\":false}", null, 200);
        assertTrue(clerk.raw("GET", root + "/sales/" + id + "/receipt", null, null).body().contains("Tea"));
    }

    @Test
    void twoRegistersCannotSellTheLastUnit() {
        var owner = register();
        var actor = new RetailData.Actor(owner.id(), owner.business(), "OWNER");
        String branch = createBranch(owner.client(), "RACE");
        String root = "/branches/" + branch;
        String product = owner.client().request("POST", "/products",
            "{\"sku\":\"LAST\",\"name\":\"Last unit\",\"price\":2.00,\"active\":true}", null, 200).get("id").asText();
        owner.client().request("POST", root + "/stock/movements",
            "{\"productId\":\"%s\",\"type\":\"OPENING\",\"delta\":1,\"reason\":\"Test\"}".formatted(product), null, 200);
        Client a = cashier(actor, branch);
        Client b = cashier(actor, branch);
        String shiftA = a.request("POST", root + "/shifts", "{\"opening\":0}", null, 200).get("shift").get("id").asText();
        String shiftB = b.request("POST", root + "/shifts", "{\"opening\":0}", null, 200).get("shift").get("id").asText();
        String input = """
            {"shiftId":"%s","lines":[{"productId":"%s","quantity":1,"expectedPrice":2.00}],"method":"CARD"}
            """;
        var left = CompletableFuture.supplyAsync(() -> a.raw("POST", root + "/sales", input.formatted(shiftA, product), "last"));
        var right = CompletableFuture.supplyAsync(() -> b.raw("POST", root + "/sales", input.formatted(shiftB, product), "last"));
        assertEquals(List.of(200, 409), List.of(left.join().statusCode(), right.join().statusCode()).stream().sorted().toList());
        assertEquals(1, data.sql.queryForObject("SELECT count(*) FROM sale WHERE branch_id=?", Integer.class,
            UUID.fromString(branch)));
    }

    @Test
    void purchasesAndTransfersPostStockMovementsOnce() {
        var owner = register().client();
        String source = createBranch(owner, "ORIGIN");
        String destination = createBranch(owner, "TARGET");
        String sourceRoot = "/branches/" + source;
        String destinationRoot = "/branches/" + destination;
        String product = owner.request("POST", "/products", """
            {"sku":"RICE","name":"Rice","price":30.00,"active":true}
            """, null, 200).get("id").asText();
        String supplier = owner.request("POST", "/suppliers", """
            {"name":"Supplier","email":"supplier@example.test","active":true}
            """, null, 200).get("id").asText();
        String purchase = owner.request("POST", sourceRoot + "/purchases", """
            {"supplier":"%s","lines":[{"productId":"%s","quantity":10}]}
            """.formatted(supplier, product), null, 200).get("purchase").get("id").asText();
        String delivery = sourceRoot + "/purchases/" + purchase + "/receive";
        String input = """
            {"reference":"delivery-1","lines":[{"productId":"%s","quantity":6}]}
            """.formatted(product);
        assertEquals("PARTIAL", owner.request("POST", delivery, input, null, 200).get("purchase").get("status").asText());
        owner.request("POST", delivery, input, null, 200);
        owner.request("POST", delivery, input.replace("delivery-1", "delivery-2"), null, 409);
        assertEquals("RECEIVED", owner.request("POST", delivery,
            input.replace("delivery-1", "delivery-2").replace("quantity\":6", "quantity\":4"),
            null, 200).get("purchase").get("status").asText());

        String transfer = owner.request("POST", "/transfers", """
            {"source":"%s","destination":"%s","lines":[{"productId":"%s","quantity":3}]}
            """.formatted(source, destination, product), null, 200).get("transfer").get("id").asText();
        String route = "/transfers/" + transfer;
        owner.request("POST", route + "/receive", null, null, 409);
        owner.request("POST", route + "/dispatch", null, null, 200);
        owner.request("POST", route + "/dispatch", null, null, 200);
        assertEquals(7, owner.request("GET", sourceRoot + "/stock", null, null, 200).get(0).get("quantity").asInt());
        assertTrue(owner.request("GET", destinationRoot + "/stock", null, null, 200).isEmpty());
        owner.request("POST", route + "/receive", null, null, 200);
        owner.request("POST", route + "/receive", null, null, 200);
        assertEquals(3, owner.request("GET", destinationRoot + "/stock", null, null, 200).get(0).get("quantity").asInt());

        String counts = destinationRoot + "/stock-counts";
        String countInput = """
            {"note":"Shelf count","lines":[{"productId":"%s","expected":3,"counted":2}]}
            """.formatted(product);
        String first = owner.request("POST", counts, countInput, null, 200).get("count").get("id").asText();
        String second = owner.request("POST", counts, countInput, null, 200).get("count").get("id").asText();
        String review = "/review?decision=POSTED";
        owner.request("POST", counts + "/" + first + review, null, null, 200);
        owner.request("POST", counts + "/" + first + review, null, null, 200);
        owner.request("POST", counts + "/" + second + review, null, null, 409);
        assertEquals(2, owner.request("GET", destinationRoot + "/stock", null, null, 200).get(0).get("quantity").asInt());
    }

    @Test
    void catalogImportPreviewsConflictsAndPostsOpeningStockOnce() {
        var owner = register();
        String branch = createBranch(owner.client(), "IMPORT");
        String second = createBranch(owner.client(), "NEXT");
        String path = "/branches/" + branch + "/catalog-imports";
        String header = "sku,name,barcode,category,price,opening_quantity\n";
        String csv = header + "APPLE,\"Apple, green\",00042,Produce,5.25,12\nPEAR,Pear,,Produce,7,";
        String payload = json.writeValueAsString(java.util.Map.of("csv", csv));
        var preview = owner.client().request("POST", path + "/preview", payload, null, 200);
        assertEquals(2, preview.get("productsToCreate").asInt());
        assertEquals(1, preview.get("openingBalancesToCreate").asInt());
        assertTrue(preview.get("errors").isEmpty());
        assertTrue(owner.client().request("GET", "/products", null, null, 200).isEmpty());

        String importBody = json.writeValueAsString(java.util.Map.of("csv", csv, "digest", preview.get("digest").asText()));
        var applied = owner.client().request("POST", path, importBody, null, 200);
        assertEquals(applied, owner.client().request("POST", path, importBody, null, 200));
        var balances = owner.client().request("GET", "/branches/" + branch + "/stock", null, null, 200);
        assertEquals(1, balances.size());
        assertEquals(12, balances.get(0).get("quantity").asInt());
        assertEquals("00042", balances.get(0).get("barcode").asText());
        var movements = owner.client().request("GET", "/branches/" + branch + "/stock/movements", null, null, 200);
        assertEquals(applied.get("id"), movements.get(0).get("source_id"));

        String invalid = csv + "\nOTHER,Other,00042,,1,1";
        var conflict = owner.client().request("POST", path + "/preview",
            json.writeValueAsString(java.util.Map.of("csv", invalid)), null, 200);
        assertEquals(2, conflict.get("errors").size());
        owner.client().request("POST", path, json.writeValueAsString(java.util.Map.of(
            "csv", invalid, "digest", conflict.get("digest").asText())), null, 409);
        owner.client().request("POST", path, json.writeValueAsString(java.util.Map.of(
            "csv", invalid, "digest", preview.get("digest").asText())), null, 400);
        assertTrue(owner.client().request("GET", "/products?q=OTHER", null, null, 200).isEmpty());

        String nextPath = "/branches/" + second + "/catalog-imports";
        var next = owner.client().request("POST", nextPath, importBody, null, 200);
        assertEquals(0, next.get("products_created").asInt());
        assertEquals(1, next.get("opening_balances_created").asInt());

        Client clerk = cashier(new RetailData.Actor(owner.id(), owner.business(), "OWNER"), branch);
        clerk.request("POST", path + "/preview", payload, null, 403);
        register().client().request("POST", path + "/preview", payload, null, 404);
    }

    @Test
    void googleRequiresAnExplicitLinkAndPreservesTheStaffIdentity() throws Exception {
        Owner owner = register();
        String email = (String) data.one("SELECT email FROM staff WHERE id=?", owner.id()).get("email");
        var user = new RetailData.SessionUser(owner.id(), 0);
        String subject = UUID.randomUUID().toString();
        try {
            var request = new MockHttpServletRequest();
            var response = new MockHttpServletResponse();
            google.success(request, response, googlePrincipal(subject, email, true));
            assertEquals("/sign-in?google=unlinked", response.getRedirectedUrl());
            assertFalse(google.linked(owner.id()));

            var staff = UsernamePasswordAuthenticationToken.authenticated(user, null, List.of());
            assertEquals(GoogleSignIn.START, google.startLink(staff, request).get("url"));
            response = new MockHttpServletResponse();
            google.success(request, response, googlePrincipal(subject, "other@example.test", true));
            assertEquals("/account?google=link-failed", response.getRedirectedUrl());
            assertFalse(google.linked(owner.id()));

            google.startLink(staff, request);
            response = new MockHttpServletResponse();
            google.success(request, response, googlePrincipal(subject, email, false));
            assertEquals("/account?google=link-failed", response.getRedirectedUrl());
            assertFalse(google.linked(owner.id()));

            google.startLink(staff, request);
            response = new MockHttpServletResponse();
            google.success(request, response, googlePrincipal(subject, email, true));
            assertEquals("/account?google=linked", response.getRedirectedUrl());
            assertTrue(google.linked(owner.id()));

            request = new MockHttpServletRequest();
            response = new MockHttpServletResponse();
            google.success(request, response, googlePrincipal(subject, email, true));
            assertEquals("/register", response.getRedirectedUrl());
            assertEquals(user, contexts.loadDeferredContext(request).get().getAuthentication().getPrincipal());

            data.sql.update("UPDATE staff SET active=false WHERE id=?", owner.id());
            response = new MockHttpServletResponse();
            google.success(new MockHttpServletRequest(), response, googlePrincipal(subject, email, true));
            assertEquals("/sign-in?google=unlinked", response.getRedirectedUrl());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static UsernamePasswordAuthenticationToken googlePrincipal(String subject, String email, boolean verified) {
        var now = java.time.Instant.now();
        var token = new OidcIdToken("test", now, now.plusSeconds(300),
            java.util.Map.of("sub", subject, "email", email, "email_verified", verified));
        return UsernamePasswordAuthenticationToken.authenticated(new DefaultOidcUser(List.of(), token), null, List.of());
    }

    private Client cashier(RetailData.Actor owner, String branch) {
        String mail = UUID.randomUUID() + "@example.test";
        var invite = identity.invite(owner, mail, "Cashier", IdentityService.Role.CASHIER, List.of(UUID.fromString(branch)));
        identity.consume(invite.token(), "integration password 123", "INVITE");
        Client client = new Client();
        client.login(mail);
        return client;
    }

    private record Owner(Client client, UUID id, UUID business) {}

    private Owner register() {
        Client client = new Client();
        String email = UUID.randomUUID() + "@example.test";
        JsonNode row = client.request("POST", "/provisioning", """
            {"businessName":"Test Shop","currency":"INR","name":"Owner","email":"%s","password":"integration password 123"}
            """.formatted(email), null, 201);
        client.login(email);
        return new Owner(client, UUID.fromString(row.get("ownerId").asText()), UUID.fromString(row.get("businessId").asText()));
    }

    private String createBranch(Client client, String code) {
        return client.request("POST", "/branches", """
            {"code":"%s","name":"Pilot branch","zone":"UTC","address":"Market street","active":true}
            """.formatted(code), null, 200).get("id").asText();
    }

    private class Client {
        private final HttpClient http = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        private String csrf;

        Client() {
            csrf = request("GET", "/auth/csrf", null, null, 200).get("token").asText();
        }

        void login(String email) {
            request("POST", "/auth/login", """
                {"email":"%s","password":"integration password 123"}
                """.formatted(email), null, 200);
        }

        JsonNode request(String method, String path, String body, String key, int status) {
            var response = raw(method, path, body, key);
            assertEquals(status, response.statusCode(), method + " " + path + " " + response.body());
            return response.body().isBlank() ? null : json.readTree(response.body());
        }

        HttpResponse<String> raw(String method, String path, String body, String key) {
            var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1" + path));
            if (csrf != null) request.header("X-CSRF-TOKEN", csrf);
            if (key != null) request.header("Idempotency-Key", key);
            if (path.equals("/provisioning")) request.header("X-Provisioning-Key", "integration-test-provision-key-12345");
            if (body != null) request.header("Content-Type", "application/json");
            try {
                return http.send(request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }
}
