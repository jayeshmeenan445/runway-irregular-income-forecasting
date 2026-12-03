
package com.runway.identity.web;

import com.runway.identity.service.EmailAlreadyRegisteredException;
import com.runway.identity.service.RegistrationService;
import com.runway.identity.web.dto.RegistrationRequest;

import jakarta.validation.Valid;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

@Controller
public class RegistrationController {

    private final RegistrationService registrationService;

    public RegistrationController(
            RegistrationService registrationService
    ) {
        this.registrationService = registrationService;
    }

    @GetMapping("/register")
    public String showRegistrationForm(Model model) {

        model.addAttribute(
                "registrationRequest",
                new RegistrationRequest("", "", "")
        );

        return "register";
    }

    @PostMapping("/register")
    public String register(
            @Valid
            @ModelAttribute("registrationRequest")
            RegistrationRequest request,
            BindingResult bindingResult,
            Model model
    ) {

        if (bindingResult.hasErrors()) {
            return "register";
        }

        try {
            registrationService.register(
                    request.email(),
                    request.password(),
                    request.displayName()
            );

            return "redirect:/login?registered";

        } catch (EmailAlreadyRegisteredException exception) {

            model.addAttribute(
                    "registrationError",
                    exception.getMessage()
            );

            return "register";
        }
    }
}
