package com.runway.security;

import com.runway.accounts.domain.Account;
import com.runway.accounts.repository.AccountRepository;
import com.runway.audit.domain.AuditEvent;
import com.runway.audit.repository.AuditEventRepository;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:runway-web-isolation;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"
})
@AutoConfigureMockMvc
@Transactional
class UserDataIsolationIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private AuditEventRepository auditEventRepository;

    private AppUser userA;
    private AppUser userB;

    @BeforeEach
    void setUp() {

        LocalDateTime timestamp =
                LocalDateTime.of(2026, 12, 1, 10, 0);

        userA = appUserRepository.save(
                new AppUser(
                        "webusera@example.com",
                        "test-hash-a",
                        "Web User A",
                        timestamp
                )
        );

        userB = appUserRepository.save(
                new AppUser(
                        "webuserb@example.com",
                        "test-hash-b",
                        "Web User B",
                        timestamp
                )
        );

        accountRepository.save(
                new Account(
                        userA.getId(),
                        "User A Private Account",
                        "INR",
                        500000,
                        LocalDate.of(2026, 12, 1),
                        timestamp
                )
        );

        accountRepository.save(
                new Account(
                        userB.getId(),
                        "User B Private Account",
                        "INR",
                        900000,
                        LocalDate.of(2026, 12, 1),
                        timestamp
                )
        );

        auditEventRepository.save(
                new AuditEvent(
                        userA.getId(),
                        "LOGIN",
                        "SUCCESS",
                        timestamp,
                        "User A audit entry"
                )
        );

        auditEventRepository.save(
                new AuditEvent(
                        userB.getId(),
                        "LOGIN",
                        "SUCCESS",
                        timestamp,
                        "User B audit entry"
                )
        );
    }

    @Test
    @WithMockUser(username = "webusera@example.com")
    void accountsPageShouldOnlyDisplayAuthenticatedUsersAccounts()
            throws Exception {

        mockMvc.perform(get("/accounts"))
                .andExpect(status().isOk())
                .andExpect(content().string(
                        org.hamcrest.Matchers.containsString(
                                "User A Private Account"
                        )
                ))
                .andExpect(content().string(
                        org.hamcrest.Matchers.not(
                                org.hamcrest.Matchers.containsString(
                                        "User B Private Account"
                                )
                        )
                ));
    }

    @Test
    @WithMockUser(username = "webusera@example.com")
    void auditPageShouldOnlyDisplayAuthenticatedUsersEvents()
            throws Exception {

        mockMvc.perform(get("/audit"))
                .andExpect(status().isOk())
                .andExpect(content().string(
                        org.hamcrest.Matchers.containsString(
                                "User A audit entry"
                        )
                ))
                .andExpect(content().string(
                        org.hamcrest.Matchers.not(
                                org.hamcrest.Matchers.containsString(
                                        "User B audit entry"
                                )
                        )
                ));
    }

    @Test
    void accountsPageShouldRequireAuthentication()
            throws Exception {

        mockMvc.perform(get("/accounts"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("http://localhost/login"));
    }

    @Test
    void auditPageShouldRequireAuthentication()
            throws Exception {

        mockMvc.perform(get("/audit"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("http://localhost/login"));
    }
}