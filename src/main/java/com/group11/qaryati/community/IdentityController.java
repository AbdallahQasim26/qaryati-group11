package com.group11.qaryati.community;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.group11.qaryati.auth.ApiPrincipal;
import com.group11.qaryati.common.exception.ValidationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/community")
class IdentityController {
    record IdentityInput(@NotBlank @Size(max=120) String displayName,
            @Pattern(regexp="[a-z0-9_]{3,30}") String username,
            @NotBlank @Pattern(regexp="OLIVE|GOLD|CLAY") String avatar,
            @NotBlank @Pattern(regexp="GROVE|IVORY|TATREEZ") String cover,
            @Pattern(regexp="ar|en") String preferredLanguage,
            @Size(max=300) String website, @Size(max=500) String rootsDescription,
            Boolean publicProfile, Boolean publicMembership,
            @NotNull @Size(max=5) List<@NotNull @Positive Long> connections) {
        String safeWebsite() {
            if (website == null || website.isBlank()) return null;
            try {
                var uri = URI.create(website.strip());
                if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost()!=null && uri.getUserInfo()==null)
                    return uri.toString();
            } catch (IllegalArgumentException malformed) {
                // Handled below as an invalid public link.
            }
            throw new ValidationException("Enter a valid HTTPS website");
        }
    }

    private final IdentityService identity;
    IdentityController(IdentityService identity) { this.identity=identity; }

    @GetMapping("/identity")
    Map<String,Object> own(@AuthenticationPrincipal ApiPrincipal user) { return identity.own(user.id()); }

    @PutMapping("/identity")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void update(@AuthenticationPrincipal ApiPrincipal user, @Valid @RequestBody IdentityInput input) {
        identity.update(user.id(),input);
    }

    @GetMapping("/profiles/{id}")
    Map<String,Object> publicProfile(@PathVariable UUID id) { return identity.publicProfile(id); }

    @GetMapping("/localities/{village}/members")
    List<Map<String,Object>> members(@PathVariable long village, @RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="12") int size) { return identity.members(village,page,size); }

    @GetMapping("/my-memories")
    List<Map<String,Object>> memories(@AuthenticationPrincipal ApiPrincipal user, @RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="12") int size) { return identity.memories(user.id(),page,size); }
}
