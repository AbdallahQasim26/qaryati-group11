package com.group11.qaryati.review;

import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;

import com.group11.qaryati.auth.ApiPrincipal;

@RestController
@RequestMapping("/api/v1/edit-requests")
public class EditRequestController {
    private final EditRequestService service;

    public EditRequestController(EditRequestService service) { this.service = service; }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('VISITOR','EDITOR','VERIFIER','ADMIN')")
    public Map<String, Object> submit(@Valid @RequestBody EditDtos.SubmitRequest body,
            @AuthenticationPrincipal ApiPrincipal editor) {
        Long id = service.submit(body, editor);
        return Map.of("id", id, "status", "PENDING");
    }

    @GetMapping("/mine")
    public List<EditDtos.RequestItem> mine(@AuthenticationPrincipal ApiPrincipal identity,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return service.mine(identity.id(), page, size);
    }

    @GetMapping("/pending")
    @PreAuthorize("hasAnyRole('VERIFIER','ADMIN')")
    public List<EditDtos.RequestItem> pending(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return service.pending(page, size);
    }

    @GetMapping("/{id}")
    public EditDtos.RequestDetail detail(@PathVariable Long id,
            @AuthenticationPrincipal ApiPrincipal identity) {
        return service.detail(id, identity);
    }

    @PostMapping("/{id}/review")
    @PreAuthorize("hasAnyRole('VERIFIER','ADMIN')")
    public EditDtos.RequestItem review(@PathVariable Long id,
            @Valid @RequestBody EditDtos.ReviewRequest body,
            @AuthenticationPrincipal ApiPrincipal reviewer) {
        return service.review(id, body.decision(), body.comment(), reviewer, body.evidence());
    }
}
