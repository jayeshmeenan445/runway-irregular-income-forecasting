
package com.runway.bills;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

@Disabled("Manual diagnostic: requires exclusive access to the local Runway database")
class RecurringBillDatabaseDiagnosticTest {

    private static final String DB_URL =
            "jdbc:h2:file:./data/runway;MODE=PostgreSQL;"
            + "DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH";

    @Test
    void inspectRecurringBillSourceTransactions() throws Exception {

        try (Connection connection =
                     DriverManager.getConnection(DB_URL, "sa", "");
             Statement statement = connection.createStatement()) {

            connection.setReadOnly(true);

            System.out.println("\n=== TRANSACTION COUNTS BY ACCOUNT ===");

            try (ResultSet rs = statement.executeQuery("""
                SELECT account_id,
                       user_id,
                       COUNT(*) AS total_transactions,
                       SUM(CASE WHEN amount_minor < 0 THEN 1 ELSE 0 END)
                           AS debit_count
                FROM ledger_transaction
                GROUP BY account_id, user_id
                ORDER BY account_id
                """)) {

                while (rs.next()) {
                    System.out.println(
                            "Account: " + rs.getString("account_id")
                            + " | User: " + rs.getString("user_id")
                            + " | Total: " + rs.getInt("total_transactions")
                            + " | Debits: " + rs.getInt("debit_count")
                    );
                }
            }

            System.out.println("\n=== ACTUAL DEBIT TRANSACTIONS ===");

            try (ResultSet rs = statement.executeQuery("""
                SELECT account_id,
                       transaction_date,
                       description,
                       amount_minor,
                       category
                FROM ledger_transaction
                WHERE amount_minor < 0
                ORDER BY account_id, transaction_date
                LIMIT 100
                """)) {

                while (rs.next()) {
                    System.out.println(
                            "Account: " + rs.getString("account_id")
                            + " | Date: " + rs.getDate("transaction_date")
                            + " | Description: " + rs.getString("description")
                            + " | Amount: " + rs.getLong("amount_minor")
                            + " | Category: " + rs.getString("category")
                    );
                }
            }
        }
    }
}
