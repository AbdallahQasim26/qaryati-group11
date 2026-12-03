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
@RequestMapping("/api/v1/admin/community/reports")
public class CommunityModerationController {
    private final CommunityModerationService service;

    CommunityModerationController(CommunityModerationService service) {
        this.service=service;
    }

    @GetMapping
    public List<Map<String,Object>> queue(@RequestParam(defaultValue="false") boolean reviewed,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return service.queue(reviewed,page,size);
    }

    @PostMapping("/{id}/inspection")
    public Map<String,Object> inspect(@AuthenticationPrincipal ApiPrincipal admin,@PathVariable UUID id) {
        return service.inspect(admin,id);
    }

    @PostMapping("/{id}/decision")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decide(@AuthenticationPrincipal ApiPrincipal admin,@PathVariable UUID id,@Valid @RequestBody CommunityInput.Moderation input) {
        service.decide(admin,id,input);
    }
}

