package com.example.atm.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "customers", uniqueConstraints = {
        @UniqueConstraint(name = "uk_customer_name", columnNames = "name"),
        @UniqueConstraint(name = "uk_customer_number", columnNames = "customer_number")
})
public class Customer {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_number", nullable = false, unique = true, length = 20)
    private String customerNumber;

    @Column(nullable = false, unique = true, length = 100)
    private String name;

    @Column(name = "pin_hash", nullable = false, length = 100)
    private String pinHash;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal balance = BigDecimal.ZERO;

    protected Customer() {}

    public Customer(String customerNumber, String name, String pinHash) {
        this.customerNumber = customerNumber;
        this.name = name;
        this.pinHash = pinHash;
    }

    public Long getId() { return id; }
    public String getCustomerNumber() { return customerNumber; }
    public String getName() { return name; }
    public String getPinHash() { return pinHash; }
    public BigDecimal getBalance() { return balance; }

    public void credit(BigDecimal amount) {
        balance = balance.add(amount);
    }

    public void debit(BigDecimal amount) {
        if (balance.compareTo(amount) < 0) {
            throw new IllegalArgumentException(
                    "Insufficient balance. Available balance is $" + balance.stripTrailingZeros().toPlainString() + "."
            );
        }
        balance = balance.subtract(amount);
    }
}
