package com.budgetowl.transaction.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.envelope.service.EnvelopeService;
import com.budgetowl.idempotency.web.Idempotent;
import com.budgetowl.payee.domain.Payee;
import com.budgetowl.planlink.service.PlanLinkViews.Created;
import com.budgetowl.planlink.service.PlanLinkedTransactions;
import com.budgetowl.planlink.web.PlanLinkResponses.PlanLinkResponse;
import com.budgetowl.transaction.service.DuplicateCheckService;
import com.budgetowl.transaction.service.LedgerFilter;
import com.budgetowl.transaction.service.LedgerSource;
import com.budgetowl.transaction.service.NewTransaction;
import com.budgetowl.transaction.service.TransactionChanges;
import com.budgetowl.transaction.service.TransactionPage;
import com.budgetowl.transaction.service.TransactionService;
import com.budgetowl.transaction.service.TransactionView;
import com.budgetowl.transaction.web.TransactionRequests.CreateTransactionRequest;
import com.budgetowl.transaction.web.TransactionRequests.UpdateTransactionRequest;
import com.budgetowl.transaction.web.TransactionResponses.DayTotalResponse;
import com.budgetowl.transaction.web.TransactionResponses.DuplicateCheckResponse;
import com.budgetowl.transaction.web.TransactionResponses.LedgerResponse;
import com.budgetowl.transaction.web.TransactionResponses.TransactionResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The household's transactions.
 *
 * <p>No household in any path (ADR-0026); it is resolved from the caller's verified membership
 * inside {@link TransactionService}. An {@code id} in a path is a lookup key — another household's
 * transaction is a {@code 404}, never a {@code 403}.
 *
 * <p><b>Filters are explicit typed query parameters</b>, never a generic query language in the URL
 * (docs/guides/api-style.md). Each is optional and each is a bound parameter in one query, not a
 * fragment of assembled SQL.
 */
@RestController
@RequestMapping("/api/transactions")
public class TransactionController {

    private final TransactionService transactions;
    private final EnvelopeService envelopes;
    private final PlanLinkedTransactions planLinked;
    private final DuplicateCheckService duplicates;

    private static final String AMOUNT = "^[+-]?\\d{1,15}(\\.\\d{1,4})?$";
    private static final String AMOUNT_MESSAGE =
            "must be a signed decimal with at most 4 decimal places";

    public TransactionController(
            TransactionService transactions,
            EnvelopeService envelopes,
            PlanLinkedTransactions planLinked,
            DuplicateCheckService duplicates) {
        this.transactions = transactions;
        this.envelopes = envelopes;
        this.planLinked = planLinked;
        this.duplicates = duplicates;
    }

    /**
     * The ledger, newest first.
     *
     * @param accountId one account's register; omitted for every account
     * @param categoryId one category; omitted for every category. Cannot express "uncategorised" —
     *     use {@code uncategorised=true}, because an omitted category already means "any"
     * @param uncategorised only transactions with no category: the work queue a person acts on
     * @param from inclusive lower bound on the date; {@code to} is the inclusive upper bound
     * @param search matched case-insensitively against the note and the payee's name
     * @param tagId only the rows carrying this tag, and then the envelope carries their total
     *     ({@code tagTotal}) across every page; another household's tag is {@code 404}
     * @param source {@code BANK} for only the rows a bank sync wrote or adopted ({@code synced}),
     *     {@code HAND} for every other row; omitted for both (0.9.0)
     * @param payeeId only this payee's rows; another household's payee is {@code 404} (0.9.0)
     * @param newFromBank only the rows a bank sync wrote since the caller last looked (#184); each
     *     such row carries {@code newFromBank}, for the New marker
     */
    @GetMapping
    LedgerResponse list(
            TransportAuthentication caller,
            @RequestParam(required = false) UUID accountId,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(defaultValue = "false") boolean uncategorised,
            @RequestParam(required = false) UUID tagId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate to,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) LedgerSource source,
            @RequestParam(required = false) UUID payeeId,
            @RequestParam(defaultValue = "false") boolean newFromBank,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {

        TransactionPage found =
                transactions.list(
                        caller.userId(),
                        new LedgerFilter(
                                accountId,
                                categoryId,
                                uncategorised,
                                tagId,
                                from,
                                to,
                                search,
                                source,
                                payeeId,
                                newFromBank),
                        page,
                        size);

        return new LedgerResponse(
                found.transactions().stream()
                        .map(
                                row ->
                                        found.newFromBank().contains(row.id())
                                                ? response(row).asNewFromBank()
                                                : response(row))
                        .toList(),
                found.pageTotal() == null ? null : found.pageTotal().amount(),
                found.pageTotal() == null ? null : found.pageTotal().currency().getCurrencyCode(),
                found.page(),
                found.size(),
                found.totalElements(),
                found.totalPages(),
                found.tagTotal() == null ? null : found.tagTotal().amount(),
                found.tagTotal() == null ? null : found.tagTotal().currency().getCurrencyCode(),
                found.dayTotals().stream().map(DayTotalResponse::of).toList());
    }

    /** {@code OWNER} or {@code MEMBER}, enforced in the service. */
    @PostMapping
    @Idempotent
    ResponseEntity<TransactionResponse> create(
            TransportAuthentication caller, @Valid @RequestBody CreateTransactionRequest body) {
        NewTransaction requested =
                new NewTransaction(
                        body.accountId(),
                        body.date(),
                        body.amount(),
                        body.payeeName(),
                        body.categoryId(),
                        body.note(),
                        body.status(),
                        body.splitLines(),
                        body.tagsOrNone());
        if (body.planLink() != null) {
            // Attaching it to a bill or paycheck is the attach's rule to check, in the same save:
            // a refusal rolls the new transaction back with it (#115).
            Created created =
                    planLinked.create(caller.userId(), requested, body.planLink().toTarget());
            return ResponseEntity.created(
                            URI.create("/api/transactions/" + created.transaction().id()))
                    .body(linked(created));
        }
        // Filing it in an envelope is the envelope's rule to check, and happens in the same save.
        TransactionView created =
                body.envelopeId() == null
                        ? transactions.create(caller.userId(), requested)
                        : envelopes.recordInto(caller.userId(), body.envelopeId(), requested);
        return ResponseEntity.created(URI.create("/api/transactions/" + created.id()))
                .body(response(created));
    }

    /**
     * "Already recorded?" (#115): the rows that look like the one about to be saved, for a client
     * to ask before it saves. Same account, same amount (sign included), the same payee or none on
     * both, dated within three days either side. At most ten, nearest first; any member may ask.
     * Reads and writes nothing.
     *
     * @param amount the signed amount the form would save
     * @param payeeName as typed; omitted for none. A name nobody has recorded matches nothing
     * @param excludeId a row to leave out, for the edit form
     */
    @GetMapping("/duplicates")
    DuplicateCheckResponse duplicates(
            TransportAuthentication caller,
            @RequestParam @NotNull UUID accountId,
            @RequestParam @NotNull @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE)
                    String amount,
            @RequestParam @NotNull @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) @Size(max = Payee.NAME_MAX_LENGTH) String payeeName,
            @RequestParam(required = false) UUID excludeId) {
        return DuplicateCheckResponse.of(
                duplicates.check(caller.userId(), accountId, amount, date, payeeName, excludeId));
    }

    @GetMapping("/{id}")
    TransactionResponse one(TransportAuthentication caller, @PathVariable UUID id) {
        return response(transactions.get(caller.userId(), id));
    }

    /**
     * A partial update. An absent field is left alone; an explicit {@code null} on {@code
     * payeeName}, {@code categoryId} or {@code note} clears it. {@code version} says which version
     * the caller read, and a stale one is {@code 409 stale-version}.
     */
    @PatchMapping("/{id}")
    TransactionResponse update(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody UpdateTransactionRequest body) {
        TransactionChanges changes =
                new TransactionChanges(
                        body.date(),
                        body.amount(),
                        body.payeeNameChange(),
                        body.categoryIdChange(),
                        body.noteChange(),
                        body.status(),
                        body.version(),
                        body.splitsChange(),
                        body.tagsChange());
        if (body.planLink() != null) {
            return linked(
                    planLinked.update(caller.userId(), id, changes, body.planLink().toTarget()));
        }
        return response(transactions.update(caller.userId(), id, changes));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(TransportAuthentication caller, @PathVariable UUID id) {
        transactions.delete(caller.userId(), id);
    }

    /**
     * Payee names beginning with what has been typed, for the entry form's autocomplete.
     *
     * <p>Names only, and at most ten. The client needs a string to put in the field — the payee's
     * id is resolved server-side when the transaction is saved — and returning the household's
     * whole payee list to a form would leak more than the question asked for.
     */
    @GetMapping("/payee-suggestions")
    List<String> suggestPayees(
            TransportAuthentication caller, @RequestParam(defaultValue = "") String typed) {
        return transactions.suggestPayees(caller.userId(), typed);
    }

    /**
     * Payees beginning with what has been typed, each with its id (0.9.0): the web's jump bar opens
     * the ledger on one by {@code ?payeeId=}, so the page's address and the browser's history hold
     * an id, not a payee's name. What is typed here is a query parameter too; nginx's access log
     * redacts {@code typed=} (frontend/nginx.conf), so it stays out of the server's log. At most
     * ten, as above; any member.
     */
    @GetMapping("/payee-choices")
    List<TransactionResponses.PayeeChoice> payeeChoices(
            TransportAuthentication caller, @RequestParam(defaultValue = "") String typed) {
        return transactions.payeeChoices(caller.userId(), typed).stream()
                .map(payee -> new TransactionResponses.PayeeChoice(payee.id(), payee.name()))
                .toList();
    }

    private static TransactionResponse response(TransactionView transaction) {
        return TransactionResponse.of(transaction);
    }

    private static TransactionResponse linked(Created created) {
        return response(created.transaction()).withPlanLink(PlanLinkResponse.of(created.link()));
    }
}
