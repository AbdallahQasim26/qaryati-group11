package com.group11.qaryati.locality;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/villages/identity-candidates")
public class LocalityIdentityController {
    private final LocalityIdentityService identities;
    public LocalityIdentityController(LocalityIdentityService identities) { this.identities=identities; }
    @GetMapping
    public LocalityIdentityService.Candidates candidates(@RequestParam String name,
            @RequestParam(defaultValue="") String governorate,@RequestParam(defaultValue="10") int limit) {
        return identities.candidates(name,governorate,limit);
    }
}
