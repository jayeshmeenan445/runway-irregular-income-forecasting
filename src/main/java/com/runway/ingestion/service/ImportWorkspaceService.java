package com.runway.ingestion.service;

import com.runway.accounts.domain.Account;
import com.runway.accounts.repository.AccountRepository;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class ImportWorkspaceService {
    private final JdbcTemplate jdbc;
    private final AppUserRepository users;
    private final AccountRepository accounts;

    public ImportWorkspaceService(JdbcTemplate jdbc, AppUserRepository users, AccountRepository accounts) {
        this.jdbc = jdbc;
        this.users = users;
        this.accounts = accounts;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> imports(String email) {
        String userId = userId(email);
        return jdbc.queryForList("SELECT si.id, a.name AS account_name, si.original_filename, si.import_status, si.total_rows, si.imported_rows, si.skipped_rows, si.error_rows, si.created_at FROM statement_import si JOIN account a ON a.id=si.account_id AND a.user_id=si.user_id WHERE si.user_id=? ORDER BY si.created_at DESC", userId);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> transactions(String email) {
        String userId = userId(email);
        return jdbc.queryForList("SELECT t.transaction_date, t.description, t.category, t.amount_minor, a.currency_code, a.name AS account_name FROM ledger_transaction t JOIN account a ON a.id=t.account_id AND a.user_id=t.user_id WHERE t.user_id=? ORDER BY t.transaction_date DESC, t.created_at DESC FETCH FIRST 500 ROWS ONLY", userId);
    }

    public List<Account> activeAccounts(String email) {
        return accounts.findAllByUserIdAndActiveTrueOrderByNameAsc(userId(email));
    }

    public String userId(String email) {
        AppUser user = users.findByEmail(email.trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() -> new IllegalStateException("Authenticated user was not found."));
        return user.getId();
    }
}
