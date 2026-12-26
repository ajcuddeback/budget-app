package com.budgetowl.api;

import static com.budgetowl.api.AuthorizationEndpoints.protectedEndpoints;
import static com.budgetowl.api.AuthorizationEndpoints.publicEndpoints;
import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.ServletRequestPathUtils;

/**
 * Who may call what: the lists are complete, every route the application maps refuses a caller
 * without credentials, and the single role cases.
 *
 * <p>The lists live in {@link AuthorizationEndpoints}, and the sweeps over them in {@code
 * AuthorizationBrowserSweepIT}, {@code AuthorizationBearerSweepIT} and {@code
 * AuthorizationRoleSweepIT} (#171, so CI's shards can run them side by side). The completeness
 * checks here guard that one set of lists, so whichever class sweeps them, a route missing from
 * them fails here, by name.
 */
class AuthorizationIT extends ApiTestBase {

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping routes;

    /**
     * Every route the running application maps, not the list above: the legacy app's {@code GET
     * /api/user} handed every user in the database to anybody (docs/domain/legacy-app.md, defect
     * 2), and it was an endpoint nobody had added to any list. A route added without being added to
     * {@link AuthorizationEndpoints#protectedEndpoints()} is exactly that endpoint; this finds it
     * anyway.
     */
    @Test
    void answers401ToAnUnauthenticatedCallerOnEveryRouteTheApplicationMaps() {
        seedHousehold();
        UUID any = UUID.fromString("00000000-0000-4000-8000-00000000f00d");
        List<String> answered = new ArrayList<>();

        for (RequestMappingInfo info : routes.getHandlerMethods().keySet()) {
            Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
            for (String pattern : info.getPathPatternsCondition().getPatternValues()) {
                for (RequestMethod method :
                        methods.isEmpty() ? Set.of(RequestMethod.GET) : methods) {
                    String path = pattern.replaceAll("\\{[^}]+\\}", any.toString());
                    if (!path.startsWith("/api/") || isPublic(method.name(), pattern)) {
                        continue;
                    }
                    String body =
                            method == RequestMethod.GET || method == RequestMethod.DELETE
                                    ? null
                                    : "{}";
                    int status = browser().send(method.name(), path, body).status();
                    if (status != 401) {
                        answered.add(method + " " + pattern + " -> " + status);
                    }
                }
            }
        }

        assertThat(routes.getHandlerMethods()).hasSizeGreaterThan(100);
        assertThat(answered).as("routes that did not answer 401 without credentials").isEmpty();
    }

    /**
     * Whether a mapped route is one of {@link AuthorizationEndpoints#publicEndpoints()}, the
     * reviewed exceptions.
     */
    private static boolean isPublic(String method, String pattern) {
        String regex = pattern.replaceAll("\\{[^}]+\\}", "[^/]+");
        return publicEndpoints().stream()
                .anyMatch(e -> e.method().equals(method) && e.path().matches(regex));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("com.budgetowl.api.AuthorizationEndpoints#publicEndpoints")
    void doesNotDemandAuthenticationOnThePublicRoutes(Endpoint endpoint) {
        ApiResponse response = endpoint.callWith(browser());

        assertThat(response.status())
                .as("a public route may refuse the request, but never for want of credentials")
                .isNotIn(401, 403);
    }

    // ----------------------------------------------------------------------- completeness

    /**
     * Fails naming any controller endpoint that no list in {@link AuthorizationEndpoints} reaches,
     * so a new endpoint cannot ship without the 401 sweeps, whichever feature's IT forgot to list
     * it. The lists say what is tested; the application's own handler mapping says what exists.
     */
    @Test
    void listsEveryControllerEndpoint() {
        Set<Method> reached =
                Stream.concat(protectedEndpoints().stream(), publicEndpoints().stream())
                        .flatMap(this::handlersOf)
                        .collect(Collectors.toSet());

        List<String> unlisted =
                ourHandlers().entrySet().stream()
                        .filter(handler -> !reached.contains(handler.getValue().getMethod()))
                        .map(handler -> handler.getKey().toString())
                        .sorted()
                        .toList();

        assertThat(unlisted)
                .as(
                        "endpoints missing from AuthorizationEndpoints' lists (or a feature's everyRoute())")
                .isEmpty();
    }

    /**
     * The other half: a listed endpoint that no controller serves is a typo, and a typo still
     * answers {@code 401} — every {@code /api} path does — so without this the sweep would pass
     * while testing nothing.
     */
    @Test
    void everyListedEndpointReachesAController() {
        List<String> unreachable =
                Stream.concat(protectedEndpoints().stream(), publicEndpoints().stream())
                        .filter(endpoint -> handlersOf(endpoint).findAny().isEmpty())
                        .map(Endpoint::toString)
                        .toList();

        assertThat(unreachable).as("listed endpoints no controller serves").isEmpty();
    }

    private Map<RequestMappingInfo, HandlerMethod> ourHandlers() {
        return routes.getHandlerMethods().entrySet().stream()
                .filter(
                        handler ->
                                handler.getValue()
                                        .getBeanType()
                                        .getPackageName()
                                        .startsWith("com.budgetowl"))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /**
     * The controller methods Spring MVC would dispatch this endpoint to. A report's JSON and CSV
     * forms are two handlers on one path, told apart by {@code Accept} alone; authentication is
     * decided in the filter chain by path, before either is chosen, so one listed path covers both.
     */
    private Stream<Method> handlersOf(Endpoint endpoint) {
        return Stream.of(MediaType.APPLICATION_JSON_VALUE, "text/csv")
                .flatMap(accept -> handlerOf(endpoint, accept).stream())
                .distinct();
    }

    private Optional<Method> handlerOf(Endpoint endpoint, String accept) {
        String[] pathAndQuery = endpoint.path().split("\\?", 2);
        MockHttpServletRequest request =
                new MockHttpServletRequest(endpoint.method(), pathAndQuery[0]);
        request.addHeader(HttpHeaders.ACCEPT, accept);
        if (pathAndQuery.length == 2) {
            request.setQueryString(pathAndQuery[1]);
            for (String pair : pathAndQuery[1].split("&")) {
                String[] keyAndValue = pair.split("=", 2);
                request.addParameter(keyAndValue[0], keyAndValue.length == 2 ? keyAndValue[1] : "");
            }
        }
        if (endpoint.body() != null) {
            request.setContentType(MediaType.APPLICATION_JSON_VALUE);
        }
        ServletRequestPathUtils.parseAndCache(request);
        try {
            HandlerExecutionChain chain = routes.getHandler(request);
            return chain != null && chain.getHandler() instanceof HandlerMethod handler
                    ? Optional.of(handler.getMethod())
                    : Optional.empty();
        } catch (Exception noHandlerForThisAccept) {
            return Optional.empty();
        }
    }

    // ------------------------------------------------------------------------------- roles

    @Test
    void refusesAViewerTheSameOnTheBearerTransport() {
        // Rule 5: the transports behave identically. One write is enough to prove the bearer path
        // reaches the same role check; the sweep above covers which writes have one.
        seedHousehold();
        UUID any = UUID.fromString("00000000-0000-4000-8000-00000000f00d");

        ApiResponse response =
                mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone")
                        .post(
                                "/api/transfers",
                                """
                                {"fromAccountId":"%s","toAccountId":"%s","date":"2026-08-12",
                                 "amount":"1.00"}
                                """
                                        .formatted(any, any));

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.stringField("code")).isEqualTo("read-only-role");
    }

    @Test
    void letsAViewerReadTheHouseholdAndItsMembers() {
        Household household = seedHousehold();

        assertThat(household.viewer().get("/api/households/current").status()).isEqualTo(200);
        assertThat(household.viewer().get("/api/households/current/members").status())
                .isEqualTo(200);
    }

    @Test
    void letsAViewerChangeTheirOwnDisplayPreferences() {
        // Self-scoped and display-only (ADR-0022, ADR-0023): it changes what this member sees and
        // never what is recorded, so it is not one of the writes a VIEWER is refused.
        Household household = seedHousehold();

        ApiResponse response =
                household
                        .viewer()
                        .patch(
                                "/api/households/current/members/me",
                                "{\"displayCurrency\":\"EUR\",\"locale\":\"cy-GB\"}");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.stringField("displayCurrency")).isEqualTo("EUR");
    }

    @Test
    void refusesAnOwnerChangingTheirOwnRole() {
        Household household = seedHousehold();

        ApiResponse response =
                household
                        .owner()
                        .patch(
                                "/api/households/current/members/" + membershipIdOf(OWNER_EMAIL),
                                "{\"role\":\"MEMBER\"}");

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.stringField("code")).isEqualTo("own-role-unchangeable");
        assertThat(roleOf(OWNER_EMAIL)).isEqualTo("OWNER");
    }

    @Test
    void refusesAMemberPromotingThemselves() {
        Household household = seedHousehold();

        ApiResponse response =
                household
                        .member()
                        .patch(
                                "/api/households/current/members/" + membershipIdOf(MEMBER_EMAIL),
                                "{\"role\":\"OWNER\"}");

        assertThat(response.status()).isEqualTo(403);
        assertThat(roleOf(MEMBER_EMAIL)).isEqualTo("MEMBER");
    }

    @Test
    void letsAnOwnerChangeSomebodyElsesRole() {
        Household household = seedHousehold();

        ApiResponse response =
                household
                        .owner()
                        .patch(
                                "/api/households/current/members/" + membershipIdOf(VIEWER_EMAIL),
                                "{\"role\":\"MEMBER\"}");

        assertThat(response.status()).isEqualTo(200);
        assertThat(roleOf(VIEWER_EMAIL)).isEqualTo("MEMBER");
    }

    @Test
    void answers404ForAMembershipThatDoesNotExist() {
        Household household = seedHousehold();

        ApiResponse response =
                household
                        .owner()
                        .patch(
                                "/api/households/current/members/"
                                        + UUID.fromString("00000000-0000-4000-8000-00000000dead"),
                                "{\"role\":\"MEMBER\"}");

        assertThat(response.status()).isEqualTo(404);
    }

    // ------------------------------------------------------- a signed-in user with no household

    @Test
    void answers403NotACrashForASignedInUserWithNoMembership() {
        ApiClient outsider = signInWithoutAMembership();

        ApiResponse response = outsider.get("/api/households/current");

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.stringField("code")).isEqualTo("not-a-member");
    }

    @Test
    void signsInAUserWithNoMembershipToAnEmptyStateRatherThanAnError() {
        ApiClient outsider = signInWithoutAMembership();

        ApiResponse response = outsider.get("/api/auth/me");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body()).contains("\"household\":null");
    }

    /** Invited, joined, removed — and still a user, which is the state ADR-0017 describes. */
    private ApiClient signInWithoutAMembership() {
        Household household = seedHousehold();
        acceptInvitation(
                invite(household.owner(), OUTSIDER_EMAIL, "MEMBER"),
                "Edsger",
                "edsger-example-passphrase");
        household
                .owner()
                .delete("/api/households/current/members/" + membershipIdOf(OUTSIDER_EMAIL));
        return signIn(OUTSIDER_EMAIL, "edsger-example-passphrase");
    }

    private String roleOf(String email) {
        return jdbc.queryForObject(
                """
                SELECT m.role FROM household_members m JOIN users u ON u.id = m.user_id
                 WHERE u.email = CAST(? AS citext)
                """,
                String.class,
                email);
    }
}
