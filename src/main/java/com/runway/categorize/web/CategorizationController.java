
package com.runway.categorize.web;

import com.runway.categorize.CategorizationService;
import com.runway.categorize.CategorizationService.PageData;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;

@Controller
public class CategorizationController {

    private final CategorizationService service;

    public CategorizationController(CategorizationService service) {
        this.service = service;
    }

    @GetMapping("/categorization")
    public String page(Principal principal, Model model) {

        PageData data = service.getPageData(principal.getName());

        model.addAttribute("transactions", data.transactions());
        model.addAttribute("rules", data.rules());
        model.addAttribute("categories", data.categories());
        model.addAttribute("pageTitle", "Categorization · Runway");

        return "categorize/list";
    }

    @PostMapping("/categorization/run")
    public String categorizeExisting(
            Principal principal,
            RedirectAttributes redirectAttributes) {

        try {
            int count = service.categorizeUncategorized(principal.getName());

            String message;

            if (count == 0) {
                message = "No additional transactions were categorized. "
                        + "Existing categories were left unchanged.";
            } else if (count == 1) {
                message = "1 additional transaction categorized in this run.";
            } else {
                message = count
                        + " additional transactions categorized in this run.";
            }

            redirectAttributes.addFlashAttribute(
                    "successMessage",
                    message
            );

        } catch (IllegalArgumentException exception) {
            redirectAttributes.addFlashAttribute(
                    "errorMessage",
                    exception.getMessage()
            );
        }

        return "redirect:/categorization";
    }

    @PostMapping("/categorization/transactions/{id}/category")
    public String correctTransaction(
            @PathVariable String id,
            @RequestParam String category,
            @RequestParam(defaultValue = "false") boolean createRule,
            Principal principal,
            RedirectAttributes redirectAttributes) {

        try {
            service.correctTransaction(
                    principal.getName(),
                    id,
                    category,
                    createRule
            );

            redirectAttributes.addFlashAttribute(
                    "successMessage",
                    createRule
                            ? "Category updated and merchant rule saved."
                            : "Transaction category updated."
            );

        } catch (IllegalArgumentException exception) {
            redirectAttributes.addFlashAttribute(
                    "errorMessage",
                    exception.getMessage()
            );
        }

        return "redirect:/categorization";
    }

    @PostMapping("/categorization/rules")
    public String createRule(
            @RequestParam String merchant,
            @RequestParam String category,
            Principal principal,
            RedirectAttributes redirectAttributes) {

        try {
            service.createRule(
                    principal.getName(),
                    merchant,
                    category
            );

            redirectAttributes.addFlashAttribute(
                    "successMessage",
                    "Merchant rule saved."
            );

        } catch (IllegalArgumentException exception) {
            redirectAttributes.addFlashAttribute(
                    "errorMessage",
                    exception.getMessage()
            );
        }

        return "redirect:/categorization";
    }

    @PostMapping("/categorization/rules/{id}/delete")
    public String deleteRule(
            @PathVariable String id,
            Principal principal,
            RedirectAttributes redirectAttributes) {

        try {
            service.deleteRule(
                    principal.getName(),
                    id
            );

            redirectAttributes.addFlashAttribute(
                    "successMessage",
                    "Merchant rule deleted."
            );

        } catch (IllegalArgumentException exception) {
            redirectAttributes.addFlashAttribute(
                    "errorMessage",
                    exception.getMessage()
            );
        }

        return "redirect:/categorization";
    }
}
