package it.javaWS.controllers;

import java.math.BigDecimal;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import it.javaWS.models.dto.PaymentDTO;
import it.javaWS.models.entities.User;
import it.javaWS.services.PaymentService;

@RestController
@RequestMapping("/payments")
@SecurityRequirement(name = "bearerAuth")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @Operation(summary = "Registra un rimborso", description = "Registra un rimborso tra due utenti. L'importo non può superare il debito effettivo.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Rimborso registrato"),
            @ApiResponse(responseCode = "400", description = "Dati non validi"),
            @ApiResponse(responseCode = "401", description = "Non autorizzato"),
            @ApiResponse(responseCode = "409", description = "Il rimborso supera il debito effettivo") })
    @PostMapping
    public ResponseEntity<PaymentDTO> createPayment(@AuthenticationPrincipal User user,
            @RequestParam Long payeeId,
            @RequestParam BigDecimal amount,
            @RequestParam(required = false) Long groupId,
            @RequestParam(required = false) String notes) {
        return ResponseEntity.ok(paymentService.createPayment(user.getId(), payeeId, amount, groupId, notes, user.getId()));
    }

    @Operation(summary = "Registra un rimborso ricevuto", description = "Registra un rimborso in cui il creditore è l'utente autenticato e il pagatore è payerId. L'importo non può superare il debito effettivo.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Rimborso ricevuto registrato"),
            @ApiResponse(responseCode = "400", description = "Dati non validi"),
            @ApiResponse(responseCode = "401", description = "Non autorizzato"),
            @ApiResponse(responseCode = "409", description = "Il rimborso supera il debito effettivo") })
    @PostMapping("/received")
    public ResponseEntity<PaymentDTO> createReceivedPayment(@AuthenticationPrincipal User user,
            @RequestParam Long payerId,
            @RequestParam BigDecimal amount,
            @RequestParam(required = false) Long groupId,
            @RequestParam(required = false) String notes) {
        return ResponseEntity.ok(paymentService.createPayment(payerId, user.getId(), amount, groupId, notes, user.getId()));
    }

    @Operation(summary = "Dimentica il debito di un utente eliminato", description = "Registra un rimborso fittizio pari al debito residuo che un utente eliminato ha verso l'utente autenticato, azzerandolo. Con groupId il creditore deve essere un membro attivo del gruppo.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Debito dimenticato"),
            @ApiResponse(responseCode = "400", description = "Utente non eliminato, nessun debito da dimenticare o gruppo non valido"),
            @ApiResponse(responseCode = "401", description = "Non autenticato"),
            @ApiResponse(responseCode = "404", description = "Pagatore non trovato") })
    @PostMapping("/forgive")
    public ResponseEntity<PaymentDTO> forgiveDebt(@AuthenticationPrincipal User user,
            @RequestParam Long payerId,
            @RequestParam(required = false) Long groupId) {
        return ResponseEntity.ok(paymentService.forgiveDebt(user.getId(), payerId, groupId));
    }

    @Operation(summary = "Recupera i rimborsi", description = "Restituisce la cronologia dei rimborsi con paginazione. "
            + "Senza filtri: solo i rimborsi in cui l'utente autenticato è payer o payee. "
            + "Con friendId: solo i rimborsi personali (senza gruppo) tra l'utente e l'amico indicato, in entrambe le direzioni. "
            + "Con groupId: tutti i rimborsi del gruppo (riservato ai membri attivi). "
            + "friendId e groupId non possono essere usati insieme.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Cronologia rimborsi restituita"),
            @ApiResponse(responseCode = "400", description = "friendId e groupId usati insieme"),
            @ApiResponse(responseCode = "401", description = "Non autenticato"),
            @ApiResponse(responseCode = "403", description = "L'utente non è membro attivo del gruppo indicato") })
    @GetMapping
    public ResponseEntity<Page<PaymentDTO>> getPayments(@AuthenticationPrincipal User user,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) Long friendId,
            @RequestParam(required = false) Long groupId) {
        Pageable pageable = PageRequest.of(page, size);
        return ResponseEntity.ok(paymentService.getPaymentsForUser(user.getId(), friendId, groupId, pageable));
    }
}
