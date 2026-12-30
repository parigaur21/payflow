package com.payflow.reconciliation;

import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Recalculates every balance from the ledger and compares it with the stored one. */
@Service
public class Reconciliation {

    public record Run(long id, Instant ranAt, int accountsChecked, int mismatchedAccounts, long totalBalancePaise) {}

    private static final Logger log = LoggerFactory.getLogger(Reconciliation.class);
    private static final RowMapper<Run> RUN = (rs, row) -> new Run(rs.getLong("id"), rs.getTimestamp("ran_at").toInstant(),
            rs.getInt("accounts_checked"), rs.getInt("mismatched_accounts"), rs.getLong("total_balance_paise"));

    private final JdbcTemplate db;

    Reconciliation(JdbcTemplate db) {
        this.db = db;
    }

    /** One SQL statement sees one consistent moment, so payments can continue while it runs. */
    @Scheduled(cron = "${payflow.reconciliation.cron}")
    public Run run() {
        Run run = db.queryForObject("""
                INSERT INTO reconciliation_runs (accounts_checked, mismatched_accounts, total_balance_paise)
                SELECT count(*), count(*) FILTER (WHERE a.balance_paise <> coalesce(l.total, 0)), coalesce(sum(a.balance_paise), 0)
                FROM accounts a
                LEFT JOIN (SELECT account_id, sum(CASE direction WHEN 'CREDIT' THEN amount_paise ELSE -amount_paise END) AS total
                           FROM ledger_entries GROUP BY account_id) l ON l.account_id = a.id
                RETURNING *""", RUN);
        if (run.mismatchedAccounts() > 0 || run.totalBalancePaise() != 0) {
            log.error("Reconciliation found a problem: {}", run);
        }
        return run;
    }

    public List<Run> latest() {
        return db.query("SELECT * FROM reconciliation_runs ORDER BY id DESC LIMIT 5", RUN);
    }
}
