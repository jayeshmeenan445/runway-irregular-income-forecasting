package com.runway.accounts.web;

import com.runway.accounts.domain.Account;
import com.runway.accounts.service.AccountNameAlreadyExistsException;
import com.runway.accounts.service.AccountService;
import com.runway.accounts.web.dto.AccountForm;
import com.runway.accounts.web.dto.AccountSummary;
import com.runway.audit.service.AuditService;

import jakarta.validation.Valid;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import java.util.Locale;

@Controller
public class AccountController {

    private final AccountService accountService;
    private final AuditService auditService;
    private final Clock clock;

    public AccountController(
            AccountService accountService,
            AuditService auditService,
            Clock clock
    ) {
        this.accountService = accountService;
        this.auditService = auditService;
        this.clock = clock;
    }

    @GetMapping("/accounts")
    public String listAccounts(
            Principal principal,
            Model model
    ) {
        List<AccountSummary> accounts = accountService
                .findActiveAccounts(principal.getName())
                .stream()
                .map(this::toSummary)
                .toList();

        model.addAttribute("accounts", accounts);
        model.addAttribute("pageTitle", "Your accounts · Runway");

        return "accounts/list";
    }

    @GetMapping("/accounts/new")
    public String newAccount(Model model) {
        AccountForm form = new AccountForm(
                "",
                "INR",
                BigDecimal.ZERO,
                LocalDate.now(clock)
        );

        model.addAttribute("accountForm", form);
        model.addAttribute("pageTitle", "Add account · Runway");

        return "accounts/new";
    }

    @PostMapping("/accounts")
    public String createAccount(
            @Valid @ModelAttribute("accountForm") AccountForm form,
            BindingResult bindingResult,
            Principal principal,
            Model model
    ) {
        if (bindingResult.hasErrors()) {
            model.addAttribute("pageTitle", "Add account · Runway");
            return "accounts/new";
        }

        Currency currency;

        try {
            currency = Currency.getInstance(
                    form.currencyCode().trim().toUpperCase(Locale.ROOT)
            );
        } catch (IllegalArgumentException exception) {
            bindingResult.rejectValue(
                    "currencyCode",
                    "currency.invalid",
                    "Enter a supported ISO currency code"
            );

            model.addAttribute("pageTitle", "Add account · Runway");
            return "accounts/new";
        }

        int fractionDigits = currency.getDefaultFractionDigits();

        if (fractionDigits < 0) {
            bindingResult.rejectValue(
                    "currencyCode",
                    "currency.unsupported",
                    "This currency cannot be used for account balances"
            );

            model.addAttribute("pageTitle", "Add account · Runway");
            return "accounts/new";
        }

        long openingBalanceMinor;

        try {
            openingBalanceMinor = form.openingBalance()
                    .setScale(fractionDigits, RoundingMode.UNNECESSARY)
                    .movePointRight(fractionDigits)
                    .longValueExact();
        } catch (ArithmeticException exception) {
            bindingResult.rejectValue(
                    "openingBalance",
                    "balance.invalid",
                    "The amount has too many decimal places or is too large"
            );

            model.addAttribute("pageTitle", "Add account · Runway");
            return "accounts/new";
        }

        try {
            Account account = accountService.createAccount(
                    principal.getName(),
                    form.name(),
                    currency.getCurrencyCode(),
                    openingBalanceMinor,
                    form.openedOn()
            );

            auditService.record(
                    account.getUserId(),
                    "ACCOUNT_CREATED",
                    "SUCCESS",
                    "A financial account was created"
            );

        } catch (AccountNameAlreadyExistsException exception) {
            bindingResult.rejectValue(
                    "name",
                    "account.duplicate",
                    "You already have an account with this name"
            );

            model.addAttribute("pageTitle", "Add account · Runway");
            return "accounts/new";

        } catch (IllegalArgumentException exception) {
            bindingResult.reject(
                    "account.invalid",
                    exception.getMessage()
            );

            model.addAttribute("pageTitle", "Add account · Runway");
            return "accounts/new";
        }

        return "redirect:/accounts?created";
    }

    private AccountSummary toSummary(Account account) {
        Currency currency = Currency.getInstance(
                account.getCurrencyCode()
        );

        int fractionDigits = currency.getDefaultFractionDigits();

        String formattedBalance = BigDecimal.valueOf(
                account.getOpeningBalanceMinor(),
                fractionDigits
        ).toPlainString();

        return new AccountSummary(
                account.getName(),
                account.getCurrencyCode(),
                formattedBalance,
                account.getOpenedOn()
        );
    }
}