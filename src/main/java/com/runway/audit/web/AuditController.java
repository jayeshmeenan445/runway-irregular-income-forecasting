
package com.runway.audit.web;

import com.runway.audit.domain.AuditEvent;
import com.runway.audit.service.AuditService;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.security.Principal;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

@Controller
public class AuditController {

    private static final ZoneId DISPLAY_ZONE =
            ZoneId.of("Asia/Kolkata");

    private static final DateTimeFormatter DISPLAY_FORMAT =
            DateTimeFormatter.ofPattern(
                    "dd MMM yyyy, HH:mm",
                    Locale.ENGLISH
            );

    private final AuditService auditService;
    private final AppUserRepository appUserRepository;

    public AuditController(
            AuditService auditService,
            AppUserRepository appUserRepository
    ) {
        this.auditService = auditService;
        this.appUserRepository = appUserRepository;
    }

    @GetMapping("/audit")
    public String showAuditHistory(
            Principal principal,
            Model model
    ) {
        String email = principal.getName()
                .trim()
                .toLowerCase(Locale.ROOT);

        AppUser user = appUserRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalStateException(
                        "Authenticated user could not be found"
                ));

        List<AuditEventView> events = auditService
                .findRecentEvents(user.getId())
                .stream()
                .map(event -> new AuditEventView(
                        event.getId(),
                        DISPLAY_FORMAT.format(
                                event.getOccurredAt()
                                        .atZone(ZoneOffset.UTC)
                                        .withZoneSameInstant(DISPLAY_ZONE)
                        ),
                        event.getAction(),
                        event.getOutcome(),
                        event.getDetails()
                ))
                .toList();

        model.addAttribute("events", events);
        model.addAttribute("pageTitle", "Audit history · Runway");

        return "audit/list";
    }

    public record AuditEventView(
            String id,
            String occurredAt,
            String action,
            String outcome,
            String details
    ) {
    }
}
