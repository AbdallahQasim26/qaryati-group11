package com.group11.qaryati.community;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import com.group11.qaryati.auth.ApiPrincipal;

@RestController
@RequestMapping("/api/v1/admin/community")
public class CommunityModerationController {
    private final CommunityModerationService service;
    private final CommunityService content;

    CommunityModerationController(CommunityModerationService service,CommunityService content) {
        this.service=service;
        this.content=content;
    }

    @GetMapping("/reports")
    public List<Map<String,Object>> queue(@RequestParam(defaultValue="false") boolean reviewed,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return service.queue(reviewed,page,size);
    }

    @PostMapping("/reports/{id}/inspection")
    public Map<String,Object> inspect(@AuthenticationPrincipal ApiPrincipal admin,@PathVariable UUID id) {
        return service.inspect(admin,id);
    }

    @PostMapping("/reports/{id}/decision")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decide(@AuthenticationPrincipal ApiPrincipal admin,@PathVariable UUID id,@Valid @RequestBody CommunityInput.Moderation input) {
        service.decide(admin,id,input);
    }

    @GetMapping("/ambassadors")
    public List<Map<String,Object>> ambassadors(@RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="12") int size) {
        return content.ambassadorReview(page,size);
    }

    @PutMapping("/ambassadors/{village}/{profile}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void approveAmbassador(@AuthenticationPrincipal ApiPrincipal admin,@PathVariable long village,
            @PathVariable UUID profile,@RequestParam boolean approved) {
        content.approveAmbassador(admin.id(),village,profile,approved);
    }
}

