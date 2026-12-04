package com.group11.qaryati.village.details;

import com.group11.qaryati.auth.ApiPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.context.request.WebRequest;

@RestController
public class ManagedPhotoController {
    private static final String SUBMISSIONS = "/api/v1/photo-submissions";
    private static final String ADMIN = "/api/v1/admin/photos";
    private static final CacheControl PUBLIC_CACHE = CacheControl.maxAge(5, TimeUnit.MINUTES).cachePublic().mustRevalidate();
    private final ManagedPhotoService service;

    public ManagedPhotoController(ManagedPhotoService service) { this.service = service; }

    @PostMapping(path=SUBMISSIONS, consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,UUID> submit(@AuthenticationPrincipal ApiPrincipal actor, @RequestParam long villageId,
            @Valid @RequestPart PhotoSubmissionInput metadata, @RequestPart MultipartFile image) {
        metadata.validate();
        return Map.of("id", service.submit(actor,villageId,metadata,PhotoImage.prepare(image),null,null,null));
    }

    @PostMapping(SUBMISSIONS+"/{id}/correction")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,UUID> correction(@AuthenticationPrincipal ApiPrincipal actor, @PathVariable UUID id,
            @RequestParam long villageId, @Valid @RequestBody PhotoSubmissionInput metadata) {
        return Map.of("id",service.submit(actor,villageId,metadata,null,id,null,null));
    }

    @PostMapping(SUBMISSIONS+"/{id}/resubmit")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,UUID> resubmit(@AuthenticationPrincipal ApiPrincipal actor, @PathVariable UUID id,
            @RequestParam long villageId, @Valid @RequestBody PhotoSubmissionInput metadata) {
        return Map.of("id",service.submit(actor,villageId,metadata,null,null,id,null));
    }

    @PostMapping(SUBMISSIONS+"/legacy/{id}/correction")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,UUID> legacyCorrection(@AuthenticationPrincipal ApiPrincipal actor,@PathVariable long id,
            @RequestParam long villageId,@Valid @RequestBody PhotoSubmissionInput metadata) {
        return Map.of("id",service.submit(actor,villageId,metadata,null,null,null,id));
    }

    @GetMapping(SUBMISSIONS)
    public ResponseEntity<List<ManagedPhotoService.View>> mine(@AuthenticationPrincipal ApiPrincipal actor,
            @RequestParam(required=false) Long villageId,@RequestParam(defaultValue="0") int page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.list(actor,true,villageId,null,null,null,null,null,null,validPage(page)));
    }

    @GetMapping(SUBMISSIONS+"/{id}")
    public ResponseEntity<ManagedPhotoService.View> detail(@AuthenticationPrincipal ApiPrincipal actor,@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.inspect(actor,id));
    }

    @PostMapping(SUBMISSIONS+"/{id}/withdraw")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdraw(@AuthenticationPrincipal ApiPrincipal actor,@PathVariable UUID id) { service.withdraw(actor,id); }

    @GetMapping(SUBMISSIONS+"/{id}/preview.jpg")
    public ResponseEntity<byte[]> preview(@AuthenticationPrincipal ApiPrincipal actor,@PathVariable UUID id,
            @RequestParam(defaultValue="false") boolean thumbnail) {
        return jpeg(service.deliver(id,thumbnail,actor).jpeg(),CacheControl.noStore());
    }

    @GetMapping("/api/v1/villages/photo-assets/{id}/{variant:full|thumb}.jpg")
    public ResponseEntity<byte[]> image(@PathVariable UUID id,@PathVariable String variant,WebRequest request,
            @RequestHeader(name="If-None-Match",required=false) String conditional) {
        if (conditional!=null) {
            String tag=etag(service.publishedKey(id),variant);
            if (request.checkNotModified(tag))
                return ResponseEntity.status(HttpStatus.NOT_MODIFIED).cacheControl(PUBLIC_CACHE).eTag(tag).build();
        }
        var delivery=service.deliver(id,variant.equals("thumb"),null);
        return ResponseEntity.ok().cacheControl(PUBLIC_CACHE).contentType(MediaType.IMAGE_JPEG)
                .header("X-Content-Type-Options","nosniff").eTag(etag(delivery.assetKey(),variant))
                .contentLength(delivery.jpeg().length).body(delivery.jpeg());
    }

    private static String etag(String key,String variant) { return "\""+key+"-"+variant+"\""; }

    @GetMapping(ADMIN)
    public ResponseEntity<List<ManagedPhotoService.View>> list(@AuthenticationPrincipal ApiPrincipal actor,
            @RequestParam(required=false) Long villageId, @RequestParam(required=false) String q,
            @RequestParam(required=false) String status, @RequestParam(required=false) String context,
            @RequestParam(required=false) String region, @RequestParam(required=false) String historicalStatus,
            @RequestParam(required=false) Boolean missingCover, @RequestParam(defaultValue="0") int page) {
        if (q!=null && q.length()>150) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Search text is too long");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.list(actor,false,villageId,q,status,context,region,historicalStatus,missingCover,validPage(page)));
    }

    @GetMapping(ADMIN+"/summary")
    public ResponseEntity<Map<String,Object>> summary() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.summary());
    }

    @GetMapping(ADMIN+"/legacy/{villageId}")
    public ResponseEntity<List<ManagedPhotoService.Legacy>> legacy(@PathVariable long villageId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.legacy(villageId));
    }

    public record Decision(@NotNull Boolean approved,boolean verified,boolean coverEligible,
                           @NotBlank @Size(max=500) String reason) {}
    public record Action(UUID managedId,Long legacyId,@NotBlank @Size(max=20) String action,Integer displayOrder,
                         @NotBlank @Size(max=500) String reason) {}

    @PostMapping(ADMIN+"/{id}/decision")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decide(@AuthenticationPrincipal ApiPrincipal actor,@PathVariable UUID id,@Valid @RequestBody Decision command) {
        service.decide(actor,id,command.approved(),command.verified(),command.coverEligible(),command.reason().strip());
    }

    @PostMapping(ADMIN+"/localities/{villageId}/action")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void manage(@AuthenticationPrincipal ApiPrincipal actor,@PathVariable long villageId,@Valid @RequestBody Action command) {
        service.manage(actor,villageId,command.managedId(),command.legacyId(),command.action(),command.displayOrder(),command.reason().strip());
    }

    private static int validPage(int page) {
        if (page<0 || page>1000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid page");
        return page;
    }

    private static ResponseEntity<byte[]> jpeg(byte[] bytes,CacheControl cache) {
        return ResponseEntity.ok().cacheControl(cache).contentType(MediaType.IMAGE_JPEG)
                .header("X-Content-Type-Options","nosniff").contentLength(bytes.length).body(bytes);
    }
}
