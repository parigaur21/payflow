package com.payflow.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.payflow.PostgresTestConfig;
import com.payflow.auth.AuthService;
import com.payflow.wallet.InsufficientFundsException;
import com.payflow.wallet.WalletService;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@AutoConfigureMockMvc // same setup as the other tests, so Spring starts only once
@Import(PostgresTestConfig.class)
class TransferServiceTest {

    @Autowired TransferService transfers;
    @Autowired AuthService auth;
    @Autowired WalletService wallets;
    @Autowired JdbcTemplate db;

    UUID asha;
    UUID ravi;

    @BeforeEach
    void createTwoUsers() {
        asha = newUser();
        ravi = newUser();
    }

    /** After every test, whatever happened, the books must be right. */
    @AfterEach
    void booksAreCorrect() {
        assertThat(db.queryForObject("SELECT sum(balance_paise) FROM accounts", Long.class))
                .as("all balances add up to zero").isZero();
        assertThat(db.queryForObject("""
                SELECT count(*) FROM accounts a WHERE balance_paise <> (
                    SELECT coalesce(sum(CASE direction WHEN 'CREDIT' THEN amount_paise ELSE -amount_paise END), 0)
                    FROM ledger_entries l WHERE l.account_id = a.id)""", Integer.class))
                .as("accounts whose balance does not match the ledger").isZero();
    }

    @Test
    void topUpAddsMoneyAndTwoLedgerEntries() {
        Payment payment = transfers.topUp(asha, 1000);
        assertThat(balance(asha)).isEqualTo(1000);
        assertThat(db.queryForObject("SELECT count(*) FROM ledger_entries WHERE payment_id = ?", Integer.class, payment.getId()))
                .isEqualTo(2);
    }

    @Test
    void transferMovesMoney() {
        transfers.topUp(asha, 1000);
        transfers.transfer(asha, ravi, 300, "lunch");
        assertThat(balance(asha)).isEqualTo(700);
        assertThat(balance(ravi)).isEqualTo(300);
    }

    @Test
    void wholeBalanceCanBeSent() {
        transfers.topUp(asha, 1000);
        transfers.transfer(asha, ravi, 1000, null);
        assertThat(balance(asha)).isZero();
    }

    @Test
    void transferWithoutEnoughMoneyChangesNothing() {
        transfers.topUp(asha, 100);
        assertThatThrownBy(() -> transfers.transfer(asha, ravi, 101, null)).isInstanceOf(InsufficientFundsException.class);
        assertThat(balance(asha)).isEqualTo(100);
        assertThat(balance(ravi)).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM payments WHERE initiated_by = ? AND type = 'TRANSFER'",
                Integer.class, asha)).isZero();
    }

    @Test
    void badAmountsAndSelfTransfersAreRejected() {
        transfers.topUp(asha, 1000);
        assertThatThrownBy(() -> transfers.transfer(asha, ravi, 0, null)).isInstanceOf(InvalidPaymentException.class);
        assertThatThrownBy(() -> transfers.transfer(asha, ravi, -5, null)).isInstanceOf(InvalidPaymentException.class);
        assertThatThrownBy(() -> transfers.transfer(asha, asha, 5, null)).isInstanceOf(InvalidPaymentException.class);
    }

    /** Fails if rows are not locked: two threads read the same old balance. */
    @Test
    void walletCannotBeOverspentByParallelTransfers() throws Exception {
        transfers.topUp(asha, 500);
        List<Runnable> work = new ArrayList<>();
        for (int i = 0; i < 10; i++) work.add(() -> transfers.transfer(asha, ravi, 100, null));

        List<Throwable> failures = runTogether(work);

        assertThat(failures).hasSize(5).allMatch(e -> e instanceof InsufficientFundsException);
        assertThat(balance(asha)).isZero();
        assertThat(balance(ravi)).isEqualTo(500);
    }

    /** Fails if rows are locked in different orders: A to B and B to A wait for each other. */
    @Test
    void oppositeTransfersDoNotDeadlock() throws Exception {
        transfers.topUp(asha, 10_000);
        transfers.topUp(ravi, 10_000);
        List<Runnable> work = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            work.add(() -> transfers.transfer(asha, ravi, 10, null));
            work.add(() -> transfers.transfer(ravi, asha, 10, null));
        }

        assertThat(runTogether(work)).isEmpty();
        assertThat(balance(asha)).isEqualTo(10_000);
        assertThat(balance(ravi)).isEqualTo(10_000);
    }

    private UUID newUser() {
        return auth.register(UUID.randomUUID() + "@example.com", "test-pass-123", "Test User").getId();
    }

    private long balance(UUID user) {
        return wallets.walletOf(user).getBalancePaise();
    }

    /** Runs the work on 10 threads and returns whatever was thrown. */
    private static List<Throwable> runTogether(List<Runnable> work) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(10);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Throwable>> results = new ArrayList<>();
            for (Runnable job : work) {
                results.add(pool.submit(() -> {
                    start.await();
                    try {
                        job.run();
                        return null;
                    } catch (Throwable e) {
                        return e;
                    }
                }));
            }
            start.countDown();
            List<Throwable> failures = new ArrayList<>();
            for (Future<Throwable> result : results) {
                if (result.get() != null) failures.add(result.get());
            }
            return failures;
        } finally {
            pool.shutdownNow();
        }
    }
}
