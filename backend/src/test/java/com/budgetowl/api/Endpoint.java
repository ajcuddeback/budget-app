package com.budgetowl.api;

import java.util.Map;
import java.util.UUID;

/**
 * One route of the API as a test calls it: a method, a path that may hold placeholders such as
 * {@code {id}}, and a body.
 *
 * <p>Each feature's IT lists its routes as these ({@code everyRoute()}), and {@code
 * AuthorizationEndpoints} joins those lists into the one the {@code Authorization*IT} sweeps read,
 * so a route added to a feature's list is swept for {@code 401} and the {@code VIEWER} refusal too.
 */
record Endpoint(String method, String path, String body) {

    ApiResponse callWith(ApiClient client) {
        return client.send(method, path, body);
    }

    /** With {@code {id}} as the given id, in the path and the body. */
    ApiResponse callWith(ApiClient client, UUID id) {
        return resolve(Map.of("id", id)).callWith(client);
    }

    /** With {@code {id}} as the parent and {@code {entry}} as the entry under it. */
    ApiResponse callWith(ApiClient client, UUID id, UUID entry) {
        return resolve(Map.of("id", id, "entry", entry)).callWith(client);
    }

    /** With {@code {id}}, {@code {position}} and {@code {entry}}: an investment's entry. */
    ApiResponse callWith(ApiClient client, UUID id, UUID position, UUID entry) {
        return resolve(Map.of("id", id, "position", position, "entry", entry)).callWith(client);
    }

    /** With each named placeholder replaced, in the path and the body. */
    Endpoint resolve(Map<String, ?> values) {
        String resolvedPath = path;
        String resolvedBody = body;
        for (Map.Entry<String, ?> value : values.entrySet()) {
            String placeholder = "{" + value.getKey() + "}";
            String replacement = String.valueOf(value.getValue());
            resolvedPath = resolvedPath.replace(placeholder, replacement);
            resolvedBody =
                    resolvedBody == null ? null : resolvedBody.replace(placeholder, replacement);
        }
        return new Endpoint(method, resolvedPath, resolvedBody);
    }

    /**
     * With every placeholder as the same id: for a check that must come before any id is looked at,
     * such as authentication.
     */
    Endpoint withEveryPlaceholderAs(UUID id) {
        String placeholder = "\\{[a-z][A-Za-z]*\\}";
        return new Endpoint(
                method,
                path.replaceAll(placeholder, id.toString()),
                body == null ? null : body.replaceAll(placeholder, id.toString()));
    }

    boolean writes() {
        return !"GET".equals(method);
    }

    @Override
    public String toString() {
        return method + " " + path;
    }
}
