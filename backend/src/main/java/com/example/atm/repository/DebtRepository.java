package com.example.atm.repository;

import com.example.atm.domain.Customer;
import com.example.atm.domain.Debt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DebtRepository extends JpaRepository<Debt, Long> {
    Optional<Debt> findByDebtorAndCreditor(Customer debtor, Customer creditor);

    List<Debt> findByDebtorOrderByIdAsc(Customer debtor);

    List<Debt> findByCreditorOrderByIdAsc(Customer creditor);
}
