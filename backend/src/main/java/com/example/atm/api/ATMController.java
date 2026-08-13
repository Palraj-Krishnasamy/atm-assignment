package com.example.atm.api;

import com.example.atm.domain.Customer;
import com.example.atm.domain.TransactionRecord;
import com.example.atm.service.ATMService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "http://localhost:5173")
public class ATMController {
    private final ATMService service;
    private final Map<String, String> sessions = new ConcurrentHashMap<>();

    public ATMController(ATMService service) { this.service = service; }

    @GetMapping("/health")
    public Map<String, String> health() { return Map.of("status", "UP"); }

    @PostMapping("/register")
    public RegistrationResponse register(@Valid @RequestBody RegisterRequest request) {
        var result = service.register(request.name(), request.pin());
        Customer c = result.customer();
        return new RegistrationResponse(c.getCustomerNumber(), c.getName(), c.getBalance(),
                "Customer created successfully. Please save your Customer ID and PIN.");
    }

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request) {
        Customer customer = service.authenticate(request.customerId(), request.name(), request.pin());
        String token = UUID.randomUUID().toString();
        sessions.put(token, customer.getCustomerNumber());
        State customerState = state(customer);
        return new LoginResponse(token, customer.getName(), customerState);
    }

    @PostMapping("/logout")
    public Map<String, String> logout(@RequestHeader(value = "X-ATM-Session", required = false) String token) {
        if (token != null) sessions.remove(token);
        return Map.of("message", "Logged out");
    }

    @PostMapping("/deposit")
    public State deposit(@RequestHeader("X-ATM-Session") String token, @Valid @RequestBody AmountRequest request) {
        Customer c = authenticated(token);
        return state(service.deposit(c, request.amount()).customer());
    }

    @PostMapping("/withdraw")
    public State withdraw(@RequestHeader("X-ATM-Session") String token, @Valid @RequestBody MoneyRequest request) {
        Customer c = authenticated(token);
        return state(service.withdraw(c, request.amount()));
    }

    @PostMapping("/transfer")
    public State transfer(@RequestHeader("X-ATM-Session") String token, @Valid @RequestBody TransferRequest request) {
        Customer c = authenticated(token);
        return state(service.transfer(c, request.targetCustomerId(), request.amount()).sender());
    }

    @GetMapping("/transactions")
    public List<Tx> transactions(@RequestHeader("X-ATM-Session") String token) {
        Customer c = authenticated(token);
        return service.customerTransactions(c).stream().map(Tx::from).toList();
    }

    @GetMapping("/state")
    public State currentState(@RequestHeader("X-ATM-Session") String token) {
        return state(authenticated(token));
    }

    private Customer authenticated(String token) {
        if (token == null || token.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please login first.");
        }
        String customerNumber = sessions.get(token);
        if (customerNumber == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Session expired. Please login again.");
        }
        return service.findByCustomerNumber(customerNumber);
    }

    private State state(Customer c) {
        return new State(
                c.getCustomerNumber(),
                c.getName(),
                c.getBalance(),
                service.debtsOf(c),
                service.owedTo(c)
        );
    }

    public record RegisterRequest(@NotBlank String name, @NotBlank String pin) {}
    public record LoginRequest(@NotBlank String name, @NotBlank String customerId, @NotBlank String pin) {}
    public record AmountRequest(@NotNull @Positive BigDecimal amount) {}
    public record MoneyRequest(@NotNull @Positive BigDecimal amount) {}
    public record TransferRequest(@NotBlank String targetCustomerId, @NotNull @Positive BigDecimal amount) {}
    public record RegistrationResponse(String customerId, String name, BigDecimal balance, String message) {}
    public record LoginResponse(String sessionToken, String name, State state) {}
    public record State(
            String customerId,
            String name,
            BigDecimal balance,
            Map<String, BigDecimal> debts,
            Map<String, BigDecimal> owedFrom
    ) {}
    public record Tx(Long id, String type, String customer, String target, BigDecimal amount,
                     BigDecimal actualAmount, BigDecimal debtAmount, Instant createdAt) {
        static Tx from(TransactionRecord t) {
            return new Tx(t.getId(), t.getType(), t.getCustomer().getName(),
                    t.getTargetCustomer() == null ? null : t.getTargetCustomer().getName(),
                    t.getAmount(), t.getActualAmount(), t.getDebtAmount(), t.getCreatedAt());
        }
    }


}
