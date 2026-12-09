
package com.runway.categorize;

import java.time.Clock;
import java.util.Optional;

import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CategorizationServiceTest {

    private JdbcTemplate jdbc;
    private AppUserRepository users;
    private CategorizationService service;

    @BeforeEach
    void setUp() {

        jdbc = mock(JdbcTemplate.class);
        users = mock(AppUserRepository.class);

        MerchantNormalizer normalizer =
                new MerchantNormalizer();

        BuiltInKeywordCategorizer keywordCategorizer =
                mock(BuiltInKeywordCategorizer.class);

        NaiveBayesCategorizer categorizer =
                mock(NaiveBayesCategorizer.class);

        service = new CategorizationService(
                jdbc,
                users,
                normalizer,
                keywordCategorizer,
                categorizer,
                Clock.systemUTC()
        );
    }

    @Test
    void rejectsUncategorizedMerchantRuleWithoutDatabaseWrites() {

        AppUser user = mock(AppUser.class);

        when(users.findByEmail("test@example.com"))
                .thenReturn(Optional.of(user));

        when(user.getId()).thenReturn("user-1");

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> service.createRule(
                        "test@example.com",
                        "Amazon",
                        CategoryCatalog.UNCATEGORIZED
                )
        );

        assertEquals(
                "Choose a category before creating a merchant rule.",
                exception.getMessage()
        );

        verify(users).findByEmail("test@example.com");
        verifyNoInteractions(jdbc);
    }
}
