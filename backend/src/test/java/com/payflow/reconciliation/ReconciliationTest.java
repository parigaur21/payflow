package com.payflow.reconciliation;

import static org.assertj.core.api.Assertions.assertThat;

import com.payflow.PostgresTestConfig;
import com.payflow.auth.AuthService;
import com.payflow.payment.TransferService;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
@Transactional // rolled back, so the damage below never reaches other tests
class ReconciliationTest {

    @Autowired Reconciliation reconciliation;
    @Autowired TransferService transfers;
    @Autowired AuthService auth;
    @Autowired JdbcTemplate db;

    @Test
    void findsBalanceThatDoesNotMatchTheLedger() {
        UUID user = auth.register(UUID.randomUUID() + "@example.com", "test-pass-123", "Test").getId();
        transfers.topUp(user, 1000);
        Reconciliation.Run healthy = reconciliation.run();
        assertThat(healthy.mismatchedAccounts()).isZero();
        assertThat(healthy.totalBalancePaise()).isZero();

        db.update("UPDATE accounts SET balance_paise = balance_paise + 1 WHERE user_id = ?", user);
        Reconciliation.Run broken = reconciliation.run();
        assertThat(broken.mismatchedAccounts()).isEqualTo(1);
        assertThat(broken.totalBalancePaise()).isEqualTo(1);
    }
}
