package com.banking.transfer.config;

import com.banking.transfer.model.Account;
import com.banking.transfer.repository.AccountRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/** Seeds two accounts for local demos. Disable with app.seed-demo-data=false. */
@Component
@ConditionalOnProperty(name = "app.seed-demo-data", havingValue = "true")
public class DemoDataLoader implements CommandLineRunner {

    private final AccountRepository accountRepository;

    public DemoDataLoader(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    @Override
    public void run(String... args) {
        if (accountRepository.count() == 0) {
            accountRepository.saveAll(List.of(
                    new Account("ACC1000001", "Alice Johnson", new BigDecimal("5000.00"), "USD"),
                    new Account("ACC2000002", "Bob Smith", new BigDecimal("1000.00"), "USD")));
        }
    }
}
