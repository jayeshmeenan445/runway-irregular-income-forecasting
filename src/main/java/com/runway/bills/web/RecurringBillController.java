package com.runway.bills.web;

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
import com.runway.bills.RecurringBillPersistenceService;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;

@Controller
public class RecurringBillController {

    private final AccountRepository accountRepository;
    private final AppUserRepository userRepository;
    private final RecurringBillPersistenceService recurringBillService;

    public RecurringBillController(
            AccountRepository accountRepository,
            AppUserRepository userRepository,
            RecurringBillPersistenceService recurringBillService
    ) {
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.recurringBillService = recurringBillService;
    }

    @GetMapping("/bills")
    public String showBills(
            Principal principal,
            Model model
    ) {
        AppUser user = getAuthenticatedUser(principal);

        List<Account> accounts = accountRepository
                .findAllByUserIdAndActiveTrueOrderByNameAsc(user.getId());

        model.addAttribute("accounts", accounts);
        model.addAttribute("bills", List.of());
        model.addAttribute("selectedAccountId", "");

        return "bills/list";
    }

    @PostMapping("/bills/detect")
    public String detectBills(
            @RequestParam("accountId") String accountId,
            Principal principal,
            Model model
    ) {
        AppUser user = getAuthenticatedUser(principal);

        List<Account> accounts = accountRepository
                .findAllByUserIdAndActiveTrueOrderByNameAsc(user.getId());

        var results = recurringBillService.recompute(
                principal.getName(),
                accountId
        );

        model.addAttribute("accounts", accounts);
        model.addAttribute("bills", results);
        model.addAttribute("selectedAccountId", accountId);
        model.addAttribute(
                "message",
                results.isEmpty()
                        ? "No recurring bills were detected yet."
                        : results.size() + " recurring bill(s) detected."
        );

        return "bills/list";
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