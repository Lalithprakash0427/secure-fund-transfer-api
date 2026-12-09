package com.banking.transfer.service;

import com.banking.transfer.dto.TransferRequest;
import com.banking.transfer.model.Account;
import com.banking.transfer.repository.AccountRepository;
import com.banking.transfer.repository.TransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataAccessException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs against a real PostgreSQL (Docker required) to prove the guarantees that
 * mocks cannot: a genuine ROLLBACK, and correctness under concurrent load.
 */
@SpringBootTest(properties = "app.seed-demo-data=false")
@Testcontainers(disabledWithoutDocker = true)
class TransferServiceIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private TransferService transferService;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @BeforeEach
    void cleanDatabase() {
        transactionRepository.deleteAll();
        accountRepository.deleteAll();
    }

    @Test
    @DisplayName("Successful transfer is committed")
    void transfer_commits() {
        accountRepository.save(new Account("ACC1000001", "Alice", new BigDecimal("1000.00"), "USD"));
        accountRepository.save(new Account("ACC2000002", "Bob", new BigDecimal("1000.00"), "USD"));

        transferService.transfer(request("INT-1", "ACC1000001", "ACC2000002", "250.00"));

        assertThat(balanceOf("ACC1000001")).isEqualByComparingTo("750.00");
        assertThat(balanceOf("ACC2000002")).isEqualByComparingTo("1250.00");
        assertThat(transactionRepository.findByReferenceId("INT-1")).isPresent();
    }

    @Test
    @DisplayName("Debit is flushed, credit fails in the database -> the debit is rolled back")
    void transfer_rollsBackDebitWhenCreditFails() {
        // Destination balance sits at the NUMERIC(19,2) ceiling, so crediting 1.00 overflows
        // at flush time AFTER the source debit has already been sent to PostgreSQL.
        accountRepository.save(new Account("ACC1000001", "Alice", new BigDecimal("1000.00"), "USD"));
        accountRepository.save(new Account("ACC2000002", "Bob", new BigDecimal("99999999999999999.00"), "USD"));

        assertThatThrownBy(() -> transferService.transfer(request("INT-2", "ACC1000001", "ACC2000002", "1.00")))
                .isInstanceOf(DataAccessException.class);

        assertThat(balanceOf("ACC1000001")).isEqualByComparingTo("1000.00");   // debit rolled back
        assertThat(balanceOf("ACC2000002")).isEqualByComparingTo("99999999999999999.00");
        assertThat(transactionRepository.findByReferenceId("INT-2")).isEmpty();
    }

    @Test
    @DisplayName("Opposite-direction concurrent transfers neither deadlock nor lose money")
    void concurrentTransfers_conserveMoney() throws Exception {
        accountRepository.save(new Account("ACC1000001", "Alice", new BigDecimal("1000.00"), "USD"));
        accountRepository.save(new Account("ACC2000002", "Bob", new BigDecimal("1000.00"), "USD"));

        int threads = 20;                                   // 15 x A->B, 5 x B->A, 10.00 each
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Void>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final int n = i;
            final boolean forward = i % 4 != 0;
            futures.add(pool.submit(() -> {
                start.await();
                transferService.transfer(request("CONC-" + n,
                        forward ? "ACC1000001" : "ACC2000002",
                        forward ? "ACC2000002" : "ACC1000001",
                        "10.00"));
                return null;
            }));
        }
        start.countDown();
        for (Future<Void> future : futures) {
            future.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(balanceOf("ACC1000001")).isEqualByComparingTo("900.00");   // 1000 - 150 + 50
        assertThat(balanceOf("ACC2000002")).isEqualByComparingTo("1100.00");  // 1000 + 150 - 50
        assertThat(transactionRepository.count()).isEqualTo(threads);
    }

    private BigDecimal balanceOf(String accountNumber) {
        return accountRepository.findByAccountNumber(accountNumber).orElseThrow().getBalance();
    }

    private static TransferRequest request(String ref, String from, String to, String amount) {
        return new TransferRequest(ref, from, to, new BigDecimal(amount), "integration test");
    }
}
