
package com.runway.leaks.web;

import java.security.Principal;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.runway.accounts.domain.Account;
import com.runway.accounts.repository.AccountRepository;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;
import com.runway.leaks.LeakFinderAnalyzer.LeakAnalysis;
import com.runway.leaks.LeakFinderService;

@Controller
public class LeakFinderController {

    private final AccountRepository accountRepository;
    private final AppUserRepository userRepository;
    private final LeakFinderService leakFinderService;

    public LeakFinderController(
            AccountRepository accountRepository,
            AppUserRepository userRepository,
            LeakFinderService leakFinderService) {

        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.leakFinderService = leakFinderService;
    }

    @GetMapping("/leaks")
    public String showLeaks(
            Principal principal,
            Model model) {

        AppUser user = getAuthenticatedUser(principal);

        List<Account> accounts = accountRepository
                .findAllByUserIdAndActiveTrueOrderByNameAsc(user.getId());

        model.addAttribute("accounts", accounts);
        model.addAttribute("analysis", null);
        model.addAttribute("selectedAccountId", "");

        return "leaks/list";
    }

    @PostMapping("/leaks/analyze")
    public String analyzeLeaks(
            @RequestParam("accountId") String accountId,
            Principal principal,
            Model model) {

        AppUser user = getAuthenticatedUser(principal);

        List<Account> accounts = accountRepository
                .findAllByUserIdAndActiveTrueOrderByNameAsc(user.getId());

        LeakAnalysis analysis = leakFinderService.analyze(
                principal.getName(),
                accountId
        );

        model.addAttribute("accounts", accounts);
        model.addAttribute("analysis", analysis);
        model.addAttribute("selectedAccountId", accountId);

        model.addAttribute(
                "message",
                analysis.leaks().isEmpty()
                        ? "No potential leaks were detected in this account."
                        : analysis.leaks().size()
                                + " potential leak(s) detected."
        );

        return "leaks/list";
    }

    private AppUser getAuthenticatedUser(Principal principal) {

        if (principal == null || principal.getName() == null
                || principal.getName().isBlank()) {
            throw new IllegalStateException(
                    "An authenticated user is required."
            );
        }

        String email = principal.getName()
                .trim()
                .toLowerCase(Locale.ROOT);

        return userRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalStateException(
                        "Authenticated user was not found."
                ));
    }
}
