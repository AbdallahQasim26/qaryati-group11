package com.group11.qaryati.auth;

import com.group11.qaryati.review.EditDtos;
import com.group11.qaryati.review.EditRequestService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminDashboardController {
    private final AdminDashboardService dashboard;
    private final EditRequestService requests;
    public AdminDashboardController(AdminDashboardService dashboard,EditRequestService requests) {
        this.dashboard=dashboard;this.requests=requests;
    }
    @GetMapping("/overview")
    public AdminDtos.Overview overview() { return dashboard.overview(); }
    @GetMapping("/contributions")
    public EditDtos.RequestPage contributions(@RequestParam(required=false) String status,
            @RequestParam(required=false) Long villageId,@RequestParam(required=false) Long contributorId,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return requests.adminSearch(status,villageId,contributorId,page,size);
    }
    @GetMapping("/audit")
    public AdminDtos.Page<AdminDtos.Activity> audit(@RequestParam(required=false) String q,
            @RequestParam(required=false) String action,@RequestParam(required=false) Long actorId,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return dashboard.audit(q,action,actorId,page,size);
    }
    @GetMapping("/data-quality")
    public AdminDtos.QualityOverview quality(@RequestParam(defaultValue="ALL") String issue,
            @RequestParam(required=false) String q,@RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="20") int size) { return dashboard.quality(issue,q,page,size); }
}
