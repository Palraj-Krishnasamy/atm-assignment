package com.example.atm.repository;
import com.example.atm.domain.*; import org.springframework.data.jpa.repository.*; import org.springframework.data.repository.query.Param; import java.util.List;
public interface TransactionRepository extends JpaRepository<TransactionRecord,Long>{
 @Query("select t from TransactionRecord t where t.customer = :customer or t.targetCustomer = :customer order by t.createdAt desc")
 List<TransactionRecord> findRecentForCustomer(@Param("customer") Customer customer, org.springframework.data.domain.Pageable pageable);
 List<TransactionRecord> findTop20ByOrderByCreatedAtDesc();
}
