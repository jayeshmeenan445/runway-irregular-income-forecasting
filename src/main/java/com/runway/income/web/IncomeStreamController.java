
package com.runway.income.web;

import java.security.Principal;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.runway.accounts.domain.Account;
import com.runway.accounts.repository.AccountRepository;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;
import com.runway.income.IncomeStreamAnalyzer.IncomeStreamResult;
import com.runway.income.IncomeStreamPersistenceService;
import com.runway.income.IncomeStreamPersistenceService.IncomeProposalRow;
import com.runway.income.IncomeStreamPersistenceService.IncomeStreamRow;

@Controller
public class IncomeStreamController {

    private final IncomeStreamPersistenceService service;
    private final AccountRepository accountRepository;
    private final AppUserRepository userRepository;

    public IncomeStreamController(
            IncomeStreamPersistenceService service,
            AccountRepository accountRepository,
            AppUserRepository userRepository) {

        this.service = service;
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
    }

    @GetMapping("/income")
    public String page(
            Principal principal,
            @RequestParam(required = false) String accountId,
            Model model) {

        String userId = resolveUserId(principal);

        List<Account> accounts =
                accountRepository.findAllByUserIdAndActiveTrueOrderByNameAsc(
                        userId
                );

        model.addAttribute("accounts", accounts);
        model.addAttribute("pageTitle", "Income Streams · Runway");

        if (accounts.isEmpty()) {
            model.addAttribute("selectedAccountId", null);
            model.addAttribute("incomeStreams", List.of());
            model.addAttribute("incomeProposals", List.of());
            return "income/list";
        }

        String selectedAccountId = accountId;

        if (selectedAccountId == null || selectedAccountId.isBlank()) {
            selectedAccountId = accounts.getFirst().getId();
        }

        model.addAttribute("selectedAccountId", selectedAccountId);

        try {
            List<IncomeStreamRow> streams =
                    service.getIncomeStreams(
                            principal.getName(),
                            selectedAccountId
                    );

            List<IncomeProposalRow> proposals =
                    service.getIncomeProposals(
                            principal.getName(),
                            selectedAccountId
                    );

            model.addAttribute("incomeStreams", streams);
            model.addAttribute("incomeProposals", proposals);

        } catch (IllegalArgumentException exception) {
            model.addAttribute("incomeStreams", List.of());
            model.addAttribute("incomeProposals", List.of());
            model.addAttribute("errorMessage", exception.getMessage());
        }

        return "income/list";
    }

    @PostMapping("/income/recompute")
    public String recompute(
            Principal principal,
            @RequestParam String accountId,
            RedirectAttributes redirectAttributes) {

        try {
            List<IncomeStreamResult> results = service.recompute(
                    principal.getName(),
                    accountId
            );

            redirectAttributes.addFlashAttribute(
                    "successMessage",
                    results.size() + " income stream(s) analyzed. Review pending proposals below."
            );

        } catch (IllegalArgumentException | IllegalStateException exception) {
            redirectAttributes.addFlashAttribute(
                    "errorMessage",
                    exception.getMessage()
            );
        }

        redirectAttributes.addAttribute("accountId", accountId);

        return "redirect:/income";
    }

    @PostMapping("/income/proposals/accept")
    public String acceptProposal(
            Principal principal,
            @RequestParam String accountId,
            @RequestParam String proposalId,
            RedirectAttributes redirectAttributes) {

        try {
            service.acceptProposal(
                    principal.getName(),
                    accountId,
                    proposalId
            );

            redirectAttributes.addFlashAttribute(
                    "successMessage",
                    "Income proposal accepted and added to confirmed income streams."
            );

        } catch (IllegalArgumentException | IllegalStateException exception) {
            redirectAttributes.addFlashAttribute(
                    "errorMessage",
                    exception.getMessage()
            );
        }

        redirectAttributes.addAttribute("accountId", accountId);

        return "redirect:/income";
    }

    @PostMapping("/income/proposals/reject")
    public String rejectProposal(
            Principal principal,
            @RequestParam String accountId,
            @RequestParam String proposalId,
            RedirectAttributes redirectAttributes) {

        try {
            service.rejectProposal(
                    principal.getName(),
                    accountId,
                    proposalId
            );

            redirectAttributes.addFlashAttribute(
                    "successMessage",
                    "Income proposal rejected."
            );

        } catch (IllegalArgumentException | IllegalStateException exception) {
            redirectAttributes.addFlashAttribute(
                    "errorMessage",
                    exception.getMessage()
            );
        }

        redirectAttributes.addAttribute("accountId", accountId);

        return "redirect:/income";
    }

    private String resolveUserId(Principal principal) {

        if (principal == null || principal.getName() == null
                || principal.getName().isBlank()) {
            throw new IllegalStateException(
                    "Authenticated user was not found."
            );
        }

        AppUser user = userRepository.findByEmail(
                        principal.getName().trim().toLowerCase(Locale.ROOT)
                )
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Authenticated user was not found."
                        )
                );

        return user.getId();
    }
}
