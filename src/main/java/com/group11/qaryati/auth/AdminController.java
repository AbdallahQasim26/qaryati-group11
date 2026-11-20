package com.group11.qaryati.auth;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminController {
    private final AdminService service;

    public AdminController(AdminService service) { this.service = service; }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public AdminDtos.Page<AdminDtos.User> users(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required=false) String q,
            @RequestParam(required=false) String role,
            @RequestParam(required=false) Boolean active,
            @RequestParam(defaultValue="id") String sort) {
        return service.users(page,size,q,role,active,sort);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PatchMapping("/{id}/role")
    public AdminDtos.User changeRole(@PathVariable Long id,
            @Valid @RequestBody AuthDtos.ChangeRoleRequest body,
            @AuthenticationPrincipal ApiPrincipal principal) {
        return service.changeRole(id, body, principal);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PatchMapping("/{id}/active")
    public AdminDtos.User changeActive(@PathVariable Long id,
            @Valid @RequestBody AdminDtos.AccountChange body,
            @AuthenticationPrincipal ApiPrincipal principal) {
        return service.changeActive(id,body,principal);
    }
}
