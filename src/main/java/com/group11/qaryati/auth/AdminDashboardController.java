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
    public AdminDtos.Overview overview(@RequestParam(defaultValue="7") int days) { return dashboard.overview(days); }
    @GetMapping("/contributions")
    public EditDtos.RequestPage contributions(@RequestParam(required=false) String status,
            @RequestParam(required=false) Long villageId,@RequestParam(required=false) Long contributorId,
            @RequestParam(required=false) String q,@RequestParam(defaultValue="-id") String sort,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return requests.adminSearch(status,villageId,contributorId,q,sort,page,size);
    }
    @GetMapping("/audit")
    public AdminDtos.Page<AdminDtos.Activity> audit(@RequestParam(required=false) String q,
            @RequestParam(required=false) String action,@RequestParam(required=false) Long actorId,
            @RequestParam(required=false) String targetType,@RequestParam(required=false) Long targetId,
            @RequestParam(defaultValue="-occurredAt") String sort,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return dashboard.audit(q,action,actorId,targetType,targetId,sort,page,size);
    }
    @GetMapping("/data-quality")
    public AdminDtos.QualityOverview quality(@RequestParam(defaultValue="ALL") String issue,
            @RequestParam(required=false) String q,@RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="20") int size) { return dashboard.quality(issue,q,page,size); }
}
