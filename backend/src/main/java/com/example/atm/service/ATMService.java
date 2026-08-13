package com.example.atm.service;

import com.example.atm.domain.Customer;
import com.example.atm.domain.Debt;
import com.example.atm.domain.TransactionRecord;
import com.example.atm.repository.CustomerRepository;
import com.example.atm.repository.DebtRepository;
import com.example.atm.repository.TransactionRepository;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ATMService {
    private final CustomerRepository customers;
    private final DebtRepository debts;
    private final TransactionRepository transactions;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final SecureRandom random = new SecureRandom();

    public ATMService(CustomerRepository customers, DebtRepository debts, TransactionRepository transactions) {
        this.customers = customers;
        this.debts = debts;
        this.transactions = transactions;
    }

    @Transactional
    public RegistrationResult register(String name, String pin) {
        validateName(name);
        validatePin(pin);
        String normalizedName = name.trim();
        if (customers.findByNameIgnoreCase(normalizedName).isPresent()) {
            throw new IllegalArgumentException("A customer with this name already exists. Please login instead.");
        }

        String customerNumber = generateCustomerNumber();
        Customer customer = customers.save(new Customer(
                customerNumber,
                normalizedName,
                passwordEncoder.encode(pin)
        ));
        return new RegistrationResult(customer);
    }

    @Transactional(readOnly = true)
    public Customer findByCustomerNumber(String customerNumber) {
        validateCustomerNumber(customerNumber);
        return customers.findByCustomerNumber(customerNumber.trim())
                .orElseThrow(() -> new IllegalArgumentException("Customer does not exist."));
    }

    @Transactional(readOnly = true)
    public Customer authenticate(String customerNumber, String pin) {
        validateCustomerNumber(customerNumber);
        validatePin(pin);
        Customer customer = customers.findByCustomerNumber(customerNumber.trim())
                .orElseThrow(() -> new IllegalArgumentException("Invalid customer ID or PIN."));
        if (!passwordEncoder.matches(pin, customer.getPinHash())) {
            throw new IllegalArgumentException("Invalid customer ID or PIN.");
        }
        return customer;
    }

    @Transactional(readOnly = true)
    public Customer authenticate(String customerNumber, String name, String pin) {
        validateName(name);
        Customer customer = authenticate(customerNumber, pin);
        if (!customer.getName().equalsIgnoreCase(name.trim())) {
            throw new IllegalArgumentException("Invalid customer name, ID or PIN.");
        }
        return customer;
    }

    /** Backward-compatible service method used by the original assignment tests. */
    @Transactional
    public Customer login(String name) {
        validateName(name);
        return customers.findByNameIgnoreCase(name.trim())
                .orElseGet(() -> customers.save(new Customer(
                        generateCustomerNumber(), name.trim(), passwordEncoder.encode("0000"))));
    }

    @Transactional
    public DepositResult deposit(String name, BigDecimal amount) {
        validateAmount(amount);
        Customer c = require(name);
        return depositForCustomer(c, amount);
    }

    @Transactional
    public Customer withdraw(String name, BigDecimal amount) {
        validateAmount(amount);
        Customer c = require(name);
        return withdrawForCustomer(c, amount);
    }

    @Transactional
    public TransferResult transfer(String senderName, String targetName, BigDecimal requested) {
        validateName(senderName);
        validateName(targetName);
        validateAmount(requested);
        Customer sender = require(senderName);
        Customer target = getOrCreateTargetForLegacyTransfer(targetName);
        return transferForCustomers(sender, target, requested);
    }

    @Transactional
    public DepositResult deposit(Customer customer, BigDecimal amount) {
        validateAmount(amount);
        return depositForCustomer(customer, amount);
    }

    @Transactional
    public Customer withdraw(Customer customer, BigDecimal amount) {
        validateAmount(amount);
        return withdrawForCustomer(customer, amount);
    }

    @Transactional
    public TransferResult transfer(Customer sender, String targetNumber, BigDecimal requested) {
        validateAmount(requested);
        validateCustomerNumber(targetNumber);
        Customer target = customers.findByCustomerNumber(targetNumber.trim())
                .orElseThrow(() -> new IllegalArgumentException("Target customer was not found."));
        if (sender.getId().equals(target.getId())) {
            throw new IllegalArgumentException("Cannot transfer money to yourself.");
        }
        return transferForCustomers(sender, target, requested);
    }

    private DepositResult depositForCustomer(Customer c, BigDecimal amount) {
        BigDecimal remaining = amount;
        BigDecimal repaid = BigDecimal.ZERO;
        for (Debt debt : debts.findByDebtorOrderByIdAsc(c)) {
            if (remaining.signum() == 0) break;
            BigDecimal settlement = debt.getAmount().min(remaining);
            debt.reduce(settlement);
            if (debt.getAmount().signum() == 0) debts.delete(debt);
            else debts.save(debt);
            debt.getCreditor().credit(settlement);
            customers.save(debt.getCreditor());
            repaid = repaid.add(settlement);
            remaining = remaining.subtract(settlement);
        }
        if (remaining.signum() > 0) c.credit(remaining);
        customers.save(c);
        transactions.save(new TransactionRecord("DEPOSIT", c, null, amount, remaining, repaid));
        return new DepositResult(c);
    }

    private Customer withdrawForCustomer(Customer c, BigDecimal amount) {
        c.debit(amount);
        customers.save(c);
        transactions.save(new TransactionRecord("WITHDRAW", c, null, amount, amount, BigDecimal.ZERO));
        return c;
    }

    private TransferResult transferForCustomers(Customer sender, Customer target, BigDecimal requested) {
        if (sender.getId().equals(target.getId())) {
            throw new IllegalArgumentException("Cannot transfer money to yourself.");
        }

        /*
         * A transfer also acts as debt settlement. Always settle the sender's
         * existing debt to the recipient first. If the recipient owes the
         * sender, settle that opposite debt before moving any cash.
         *
         * This keeps the ledger netted: we never intentionally leave both
         * A -> B and B -> A debts outstanding for the same pair.
         */
        BigDecimal remaining = requested;

        BigDecimal senderDebt = findDebt(sender, target);
        if (senderDebt.signum() > 0) {
            BigDecimal settled = senderDebt.min(remaining);
            settle(sender, target, settled);
            remaining = remaining.subtract(settled);
        }

        if (remaining.signum() > 0) {
            BigDecimal oppositeDebt = findDebt(target, sender);
            if (oppositeDebt.signum() > 0) {
                BigDecimal settled = oppositeDebt.min(remaining);
                settle(target, sender, settled);
                remaining = remaining.subtract(settled);
            }
        }

        BigDecimal actual = sender.getBalance().min(remaining);
        if (actual.signum() > 0) {
            sender.debit(actual);
            target.credit(actual);
            customers.save(sender);
            customers.save(target);
        }

        BigDecimal shortfall = remaining.subtract(actual);
        if (shortfall.signum() > 0) {
            addDebt(sender, target, shortfall);
        }

        transactions.save(new TransactionRecord("TRANSFER", sender, target, requested, actual, shortfall));
        return new TransferResult(sender);
    }

    @Transactional(readOnly = true)
    public Map<String, BigDecimal> debtsOf(String name) {
        return debtsOf(require(name));
    }

    /**
     * Amounts this customer owes to other customers.
     */
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> debtsOf(Customer customer) {
        Map<String, BigDecimal> out = new LinkedHashMap<>();
        for (Debt debt : debts.findByDebtorOrderByIdAsc(customer)) {
            out.put(debt.getCreditor().getName(), debt.getAmount());
        }
        return out;
    }

    /**
     * Amounts other customers owe to this customer.
     */
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> owedTo(Customer customer) {
        Map<String, BigDecimal> out = new LinkedHashMap<>();
        for (Debt debt : debts.findByCreditorOrderByIdAsc(customer)) {
            out.put(debt.getDebtor().getName(), debt.getAmount());
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<TransactionRecord> customerTransactions(String name) {
        return customerTransactions(require(name));
    }

    @Transactional(readOnly = true)
    public List<TransactionRecord> customerTransactions(Customer customer) {
        return transactions.findRecentForCustomer(customer,
                org.springframework.data.domain.PageRequest.of(0, 20));
    }

    private Customer require(String name) {
        return customers.findByNameIgnoreCase(name.trim())
                .orElseThrow(() -> new IllegalArgumentException("Customer does not exist: " + name));
    }

    private Customer getOrCreateTargetForLegacyTransfer(String name) {
        return customers.findByNameIgnoreCase(name.trim())
                .orElseGet(() -> customers.save(new Customer(
                        generateCustomerNumber(), name.trim(), passwordEncoder.encode("0000"))));
    }

    private BigDecimal findDebt(Customer debtor, Customer creditor) {
        return debts.findByDebtorAndCreditor(debtor, creditor)
                .map(Debt::getAmount)
                .orElse(BigDecimal.ZERO);
    }

    private void settle(Customer debtor, Customer creditor, BigDecimal amount) {
        Debt debt = debts.findByDebtorAndCreditor(debtor, creditor).orElseThrow();
        debt.reduce(amount);
        if (debt.getAmount().signum() == 0) debts.delete(debt);
        else debts.save(debt);
    }

    private void addDebt(Customer debtor, Customer creditor, BigDecimal amount) {
        Debt debt = debts.findByDebtorAndCreditor(debtor, creditor)
                .orElseGet(() -> new Debt(debtor, creditor, BigDecimal.ZERO));
        debt.add(amount);
        debts.save(debt);
    }

    private String generateCustomerNumber() {
        String number;
        do {
            number = String.valueOf(100000 + random.nextInt(900000));
        } while (customers.findByCustomerNumber(number).isPresent());
        return number;
    }

    private void validateName(String name) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("Customer name is required.");
    }

    private void validateCustomerNumber(String number) {
        if (number == null || !number.trim().matches("\\d{6}")) {
            throw new IllegalArgumentException("Customer ID must be 6 digits.");
        }
    }

    private void validatePin(String pin) {
        if (pin == null || !pin.matches("\\d{4}")) {
            throw new IllegalArgumentException("PIN must be exactly 4 digits.");
        }
    }

    private void validateAmount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Amount must be greater than zero.");
        }
    }

    public record RegistrationResult(Customer customer) {}
    public record DepositResult(Customer customer) {}
    public record TransferResult(Customer sender) {}
}
