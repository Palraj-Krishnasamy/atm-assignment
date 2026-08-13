package com.example.atm;

import com.example.atm.domain.Customer;
import com.example.atm.domain.Debt;
import com.example.atm.repository.CustomerRepository;
import com.example.atm.repository.DebtRepository;
import com.example.atm.repository.TransactionRepository;
import com.example.atm.service.ATMService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class ATMServiceTest {
    @Autowired ATMService atmService;
    @Autowired CustomerRepository customerRepository;
    @Autowired DebtRepository debtRepository;
    @Autowired TransactionRepository transactionRepository;

    @BeforeEach
    void setUp() {
        transactionRepository.deleteAll();
        debtRepository.deleteAll();
        customerRepository.deleteAll();
    }

    @Test
    void registrationGeneratesCustomerIdAndLoginWorksWithPin() {
        var result = atmService.register("Alice", "1234");
        Customer alice = result.customer();

        assertNotNull(alice.getId());
        assertTrue(alice.getCustomerNumber().matches("\\d{6}"));
        assertEquals("Alice", alice.getName());
        assertMoneyEquals("0", alice.getBalance());
        assertNotEquals("1234", alice.getPinHash());

        Customer authenticated = atmService.authenticate(alice.getCustomerNumber(), "1234");
        assertEquals(alice.getId(), authenticated.getId());
    }

    @Test
    void loginRequiresMatchingNameCustomerIdAndPin() {
        var result = atmService.register("Alice", "1234");

        Customer authenticated = atmService.authenticate(
                result.customer().getCustomerNumber(),
                "Alice",
                "1234"
        );

        assertEquals(result.customer().getId(), authenticated.getId());

        assertThrows(IllegalArgumentException.class,
                () -> atmService.authenticate(
                        result.customer().getCustomerNumber(),
                        "Bob",
                        "1234"
                ));
    }

    @Test
    void duplicateCustomerNameIsRejected() {
        atmService.register("Alice", "1234");
        assertThrows(IllegalArgumentException.class, () -> atmService.register("Alice", "5678"));
    }

    @Test
    void invalidPinIsRejected() {
        var result = atmService.register("Alice", "1234");
        assertThrows(IllegalArgumentException.class,
                () -> atmService.authenticate(result.customer().getCustomerNumber(), "9999"));
    }

    @Test
    void invalidPinFormatIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> atmService.register("Alice", "12"));
        assertThrows(IllegalArgumentException.class, () -> atmService.register("Bob", "12ab"));
    }

    @Test
    void loginCreatesLegacyCustomerForOriginalAssignmentFlow() {
        Customer alice = atmService.login("Alice");
        assertNotNull(alice.getId());
        assertTrue(alice.getCustomerNumber().matches("\\d{6}"));
        assertEquals("Alice", alice.getName());
        assertMoneyEquals("0", alice.getBalance());
        assertEquals(1, customerRepository.count());
    }

    @Test
    void loginExistingCustomerDoesNotCreateDuplicate() {
        Customer first = atmService.login("Alice");
        Customer second = atmService.login("Alice");
        assertEquals(first.getId(), second.getId());
        assertEquals(1, customerRepository.count());
    }

    @Test
    void depositIncreasesBalanceAndRecordsTransaction() {
        atmService.login("Alice");
        atmService.deposit("Alice", new BigDecimal("100"));
        Customer alice = findCustomer("Alice");
        assertMoneyEquals("100", alice.getBalance());
        assertEquals(1, transactionRepository.count());
    }

    @Test
    void withdrawReducesBalance() {
        atmService.login("Alice");
        atmService.deposit("Alice", new BigDecimal("100"));
        atmService.withdraw("Alice", new BigDecimal("40"));
        assertMoneyEquals("60", findCustomer("Alice").getBalance());
    }

    @Test
    void withdrawMoreThanBalanceIsRejected() {
        atmService.login("Alice");
        atmService.deposit("Alice", new BigDecimal("100"));

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> atmService.withdraw("Alice", new BigDecimal("150")));

        assertEquals("Insufficient balance. Available balance is $100.", exception.getMessage());
        assertMoneyEquals("100", findCustomer("Alice").getBalance());
        assertEquals(1, transactionRepository.count());
    }

    @Test
    void transferWithSufficientBalanceMovesMoney() {
        atmService.login("Alice");
        atmService.login("Bob");
        atmService.deposit("Alice", new BigDecimal("100"));
        atmService.transfer("Alice", "Bob", new BigDecimal("40"));
        assertMoneyEquals("60", findCustomer("Alice").getBalance());
        assertMoneyEquals("40", findCustomer("Bob").getBalance());
    }

    @Test
    void transferMoreThanBalanceCreatesDebt() {
        atmService.login("Alice");
        atmService.login("Bob");
        atmService.deposit("Alice", new BigDecimal("30"));
        atmService.transfer("Alice", "Bob", new BigDecimal("100"));

        Customer alice = findCustomer("Alice");
        Customer bob = findCustomer("Bob");
        assertMoneyEquals("0", alice.getBalance());
        assertMoneyEquals("30", bob.getBalance());

        Debt debt = debtRepository.findByDebtorAndCreditor(alice, bob).orElseThrow();
        assertMoneyEquals("70", debt.getAmount());
    }

    @Test
    void depositAutomaticallySettlesDebt() {
        atmService.login("Alice");
        atmService.login("Bob");
        atmService.deposit("Alice", new BigDecimal("30"));
        atmService.transfer("Alice", "Bob", new BigDecimal("100"));
        atmService.deposit("Alice", new BigDecimal("30"));

        Customer alice = findCustomer("Alice");
        Customer bob = findCustomer("Bob");
        assertMoneyEquals("0", alice.getBalance());
        assertMoneyEquals("60", bob.getBalance());
        assertMoneyEquals("40", debtRepository.findByDebtorAndCreditor(alice, bob).orElseThrow().getAmount());
    }

    @Test
    void transferSettlesOppositeDebtBeforeCreatingNewDebt() {
        atmService.login("Alice");
        atmService.login("Bob");
        atmService.deposit("Alice", new BigDecimal("30"));
        atmService.transfer("Alice", "Bob", new BigDecimal("100"));

        Customer alice = findCustomer("Alice");
        Customer bob = findCustomer("Bob");
        assertMoneyEquals("70", debtRepository.findByDebtorAndCreditor(alice, bob).orElseThrow().getAmount());

        atmService.transfer("Bob", "Alice", new BigDecimal("100"));

        assertMoneyEquals("30", findCustomer("Alice").getBalance());
        assertTrue(debtRepository.findByDebtorAndCreditor(alice, bob).isEmpty());
        assertTrue(debtRepository.findByDebtorAndCreditor(bob, alice).isEmpty());
    }



    @Test
    void transferByDebtorSettlesItsExistingDebtBeforeCreatingAnotherDebt() {
        atmService.login("Alice");
        atmService.login("Bob");

        atmService.deposit("Alice", new BigDecimal("30"));
        atmService.transfer("Alice", "Bob", new BigDecimal("100")); // Alice owes Bob 70

        atmService.transfer("Alice", "Bob", new BigDecimal("70"));

        Customer alice = findCustomer("Alice");
        Customer bob = findCustomer("Bob");

        assertMoneyEquals("0", alice.getBalance());
        assertMoneyEquals("30", bob.getBalance());
        assertTrue(debtRepository.findByDebtorAndCreditor(alice, bob).isEmpty());
        assertTrue(debtRepository.findByDebtorAndCreditor(bob, alice).isEmpty());
    }

    @Test
    void transferByDebtorPartiallySettlesExistingDebt() {
        atmService.login("Alice");
        atmService.login("Bob");

        atmService.deposit("Alice", new BigDecimal("30"));
        atmService.transfer("Alice", "Bob", new BigDecimal("100")); // Alice owes Bob 70

        atmService.transfer("Alice", "Bob", new BigDecimal("30"));

        Customer alice = findCustomer("Alice");
        Customer bob = findCustomer("Bob");

        // The second transfer settles 30 of the existing 70 IOU.
        assertMoneyEquals("0", alice.getBalance());
        assertMoneyEquals("30", bob.getBalance());
        assertMoneyEquals("40", debtRepository.findByDebtorAndCreditor(alice, bob)
                .orElseThrow().getAmount());
    }

    @Test
    void oppositeDebtIsFullyNettedWhenTheRecipientHasTheCashFromTheOriginalTransfer() {
        atmService.login("Alice");
        atmService.login("Bob");

        atmService.deposit("Alice", new BigDecimal("30"));
        atmService.transfer("Alice", "Bob", new BigDecimal("100"));

        Customer alice = findCustomer("Alice");
        Customer bob = findCustomer("Bob");

        assertMoneyEquals("0", alice.getBalance());
        assertMoneyEquals("30", bob.getBalance());
        assertMoneyEquals("70", debtRepository.findByDebtorAndCreditor(alice, bob)
                .orElseThrow().getAmount());

        // Bob already received $30 from the first transfer.
        // The next $100 transfer first nets Alice's $70 IOU,
        // then moves Bob's available $30 cash to Alice.
        atmService.transfer("Bob", "Alice", new BigDecimal("100"));

        alice = findCustomer("Alice");
        bob = findCustomer("Bob");

        assertMoneyEquals("30", alice.getBalance());
        assertMoneyEquals("0", bob.getBalance());
        assertTrue(debtRepository.findByDebtorAndCreditor(alice, bob).isEmpty());
        assertTrue(debtRepository.findByDebtorAndCreditor(bob, alice).isEmpty());
    }

    @Test
    void owedToShowsWhoOwesTheLoggedInCustomer() {
        atmService.login("Alice");
        atmService.login("Bob");

        atmService.deposit("Alice", new BigDecimal("30"));
        atmService.transfer("Alice", "Bob", new BigDecimal("100"));

        Map<String, BigDecimal> bobOwed = atmService.owedTo(findCustomer("Bob"));

        assertEquals(1, bobOwed.size());
        assertMoneyEquals("70", bobOwed.get("Alice"));

        Map<String, BigDecimal> aliceOwes = atmService.debtsOf(findCustomer("Alice"));
        assertEquals(1, aliceOwes.size());
        assertMoneyEquals("70", aliceOwes.get("Bob"));
    }


    @Test
    void transferCannotBeMadeToSelf() {
        atmService.login("Alice");
        atmService.deposit("Alice", new BigDecimal("100"));
        assertThrows(IllegalArgumentException.class,
                () -> atmService.transfer("Alice", "Alice", new BigDecimal("50")));
        assertMoneyEquals("100", findCustomer("Alice").getBalance());
    }

    @Test
    void invalidAmountsAreRejected() {
        atmService.login("Alice");
        assertThrows(IllegalArgumentException.class, () -> atmService.deposit("Alice", BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> atmService.withdraw("Alice", new BigDecimal("-10")));
    }

    @Test
    void transactionHistoryIsRecorded() {
        atmService.login("Alice");
        atmService.login("Bob");
        atmService.deposit("Alice", new BigDecimal("100"));
        atmService.withdraw("Alice", new BigDecimal("20"));
        atmService.transfer("Alice", "Bob", new BigDecimal("30"));
        assertEquals(3, atmService.customerTransactions("Alice").size());
    }

    private Customer findCustomer(String name) {
        return customerRepository.findByNameIgnoreCase(name).orElseThrow();
    }

    private void assertMoneyEquals(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "Expected $" + expected + " but was $" + actual);
    }

}
