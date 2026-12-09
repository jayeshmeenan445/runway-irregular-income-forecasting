
package com.runway.categorize.web;

import com.runway.categorize.CategorizationService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class CategorizationControllerTest {

    private CategorizationService service;
    private CategorizationController controller;
    private RedirectAttributes redirectAttributes;
    private Principal principal;

    @BeforeEach
    void setUp() {
        service = mock(CategorizationService.class);
        controller = new CategorizationController(service);
        redirectAttributes = mock(RedirectAttributes.class);
        principal = () -> "test@example.com";
    }

    @Test
    void shouldExplainWhenNoAdditionalTransactionsAreCategorized() {
        when(service.categorizeUncategorized("test@example.com"))
                .thenReturn(0);

        String result = controller.categorizeExisting(
                principal,
                redirectAttributes
        );

        assertEquals("redirect:/categorization", result);

        verify(redirectAttributes).addFlashAttribute(
                "successMessage",
                "No additional transactions were categorized. "
                        + "Existing categories were left unchanged."
        );
    }

    @Test
    void shouldShowSingularMessageWhenOneTransactionIsCategorized() {
        when(service.categorizeUncategorized("test@example.com"))
                .thenReturn(1);

        controller.categorizeExisting(principal, redirectAttributes);

        verify(redirectAttributes).addFlashAttribute(
                "successMessage",
                "1 additional transaction categorized in this run."
        );
    }

    @Test
    void shouldShowPluralMessageWhenMultipleTransactionsAreCategorized() {
        when(service.categorizeUncategorized("test@example.com"))
                .thenReturn(3);

        controller.categorizeExisting(principal, redirectAttributes);

        verify(redirectAttributes).addFlashAttribute(
                "successMessage",
                "3 additional transactions categorized in this run."
        );
    }

    @Test
    void shouldDisplayErrorWhenCategorizationFails() {
        when(service.categorizeUncategorized("test@example.com"))
                .thenThrow(new IllegalArgumentException("Categorization failed."));

        controller.categorizeExisting(principal, redirectAttributes);

        verify(redirectAttributes).addFlashAttribute(
                "errorMessage",
                "Categorization failed."
        );
    }
}
