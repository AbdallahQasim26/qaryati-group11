package com.group11.qaryati.community;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import com.group11.qaryati.auth.ApiPrincipal;
import com.group11.qaryati.review.EditDtos;

@RestController
@RequestMapping("/api/v1/community")
public class CommunityController {
    private final CommunityService content;
    private final CommunityContactService contact;
    private final CommunityModerationService moderation;

    CommunityController(CommunityService content, CommunityContactService contact, CommunityModerationService moderation) {
        this.content=content;
        this.contact=contact;
        this.moderation=moderation;
    }

    @GetMapping("/localities")
    public List<Map<String,Object>> discover(@AuthenticationPrincipal ApiPrincipal user,
            @RequestParam(defaultValue="") String name,@RequestParam(defaultValue="false") boolean joined,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,
            @RequestParam(defaultValue="") String region) {
        return content.discover(name,viewer(user),joined,page,size,region);
    }

    @GetMapping("/localities/{village}")
    public Map<String,Object> locality(@AuthenticationPrincipal ApiPrincipal user,@PathVariable long village) {
        return content.locality(village,viewer(user));
    }

    @PutMapping("/localities/{village}/membership")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void join(@AuthenticationPrincipal ApiPrincipal user,@PathVariable long village) {
        content.membership(user.id(),village,true);
    }

    @DeleteMapping("/localities/{village}/membership")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(@AuthenticationPrincipal ApiPrincipal user,@PathVariable long village) {
        content.membership(user.id(),village,false);
    }

    @GetMapping("/me")
    public Map<String,Object> profile(@AuthenticationPrincipal ApiPrincipal user) {
        return content.profile(user.id());
    }

    @PutMapping("/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void saveProfile(@AuthenticationPrincipal ApiPrincipal user,@Valid @RequestBody CommunityInput.Profile input) {
        content.profile(user.id(),input);
    }

    @GetMapping("/localities/{village}/ambassadors")
    public List<Map<String,Object>> ambassadors(@PathVariable long village,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return content.ambassadors(village,page,size);
    }

    @GetMapping("/ambassadors")
    public List<Map<String,Object>> ambassadors(@RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="20") int size) {
        return content.ambassadors(null,page,size);
    }

    @PutMapping("/localities/{village}/ambassador")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void volunteer(@AuthenticationPrincipal ApiPrincipal user,@PathVariable long village,
            @Valid @RequestBody CommunityInput.Ambassador input) {
        content.ambassador(user.id(),village,input);
    }

    @DeleteMapping("/localities/{village}/ambassador")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdraw(@AuthenticationPrincipal ApiPrincipal user,@PathVariable long village) {
        content.withdraw(user.id(),village);
    }

    @GetMapping("/posts")
    public List<Map<String,Object>> posts(@AuthenticationPrincipal ApiPrincipal user,@RequestParam(required=false) Long village,
            @RequestParam(required=false) CommunityInput.Kind kind,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return content.posts(village,viewer(user),kind,page,size);
    }

    @PostMapping("/localities/{village}/posts")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,UUID> post(@AuthenticationPrincipal ApiPrincipal user,@PathVariable long village,
            @Valid @RequestBody CommunityInput.Post input) {
        return Map.of("id",content.post(user.id(),village,input));
    }

    @PutMapping("/posts/{post}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void editPost(@AuthenticationPrincipal ApiPrincipal user,@PathVariable UUID post,
            @Valid @RequestBody CommunityInput.Post input) {
        content.editPost(user.id(),post,input);
    }

    @DeleteMapping("/posts/{post}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deletePost(@AuthenticationPrincipal ApiPrincipal user,@PathVariable UUID post) {
        content.deletePost(user.id(),post);
    }

    @GetMapping("/posts/{post}/replies")
    public List<Map<String,Object>> replies(@AuthenticationPrincipal ApiPrincipal user,@PathVariable UUID post,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return content.replies(post,viewer(user),page,size);
    }

    @PostMapping("/posts/{post}/replies")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,UUID> reply(@AuthenticationPrincipal ApiPrincipal user,@PathVariable UUID post,
            @Valid @RequestBody CommunityInput.Reply input) {
        return Map.of("id",content.reply(user.id(),post,input.body()));
    }

    @PutMapping("/posts/{post}/replies/{reply}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void editReply(@AuthenticationPrincipal ApiPrincipal user,@PathVariable UUID post,@PathVariable UUID reply,
            @Valid @RequestBody CommunityInput.Reply input) {
        content.editReply(user.id(),post,reply,input.body());
    }

    @DeleteMapping("/posts/{post}/replies/{reply}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteReply(@AuthenticationPrincipal ApiPrincipal user,@PathVariable UUID post,@PathVariable UUID reply) {
        content.deleteReply(user.id(),post,reply);
    }

    @PutMapping("/posts/{post}/replies/{reply}/helpful")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void helpful(@AuthenticationPrincipal ApiPrincipal user,@PathVariable UUID post,@PathVariable UUID reply,
            @RequestParam(defaultValue="true") boolean selected) {
        content.helpful(user.id(),post,reply,selected);
    }

    @PutMapping("/posts/{post}/reaction")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void react(@AuthenticationPrincipal ApiPrincipal user,@PathVariable UUID post,
            @RequestParam(required=false) UUID reply,@RequestParam(defaultValue="true") boolean selected) {
        content.reaction(user.id(),post,reply,selected);
    }

    @GetMapping("/contacts")
    public List<Map<String,Object>> contacts(@AuthenticationPrincipal ApiPrincipal user,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return contact.contacts(user.id(),page,size);
    }

    @PostMapping("/contacts")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,UUID> request(@AuthenticationPrincipal ApiPrincipal user,@Valid @RequestBody CommunityInput.Contact input) {
        return Map.of("id",contact.request(user.id(),input));
    }

    @PutMapping("/contacts/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decide(@AuthenticationPrincipal ApiPrincipal user,@PathVariable UUID id,
            @RequestParam CommunityInput.ContactDecision decision) {
        contact.decide(user.id(),id,decision);
    }

    @GetMapping("/conversations")
    public List<Map<String,Object>> conversations(@AuthenticationPrincipal ApiPrincipal user,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return contact.conversations(user.id(),page,size);
    }

    @GetMapping("/conversations/{id}/messages")
    public List<Map<String,Object>> history(@AuthenticationPrincipal ApiPrincipal user,@PathVariable UUID id,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return contact.history(user.id(),id,page,size);
    }

    @PutMapping("/conversations/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void read(@AuthenticationPrincipal ApiPrincipal user,@PathVariable UUID id) {
        contact.read(user.id(),id);
    }

    @PostMapping("/conversations/{id}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,UUID> send(@AuthenticationPrincipal ApiPrincipal user,@PathVariable UUID id,
            @Valid @RequestBody CommunityInput.Message input) {
        return Map.of("id",contact.send(user.id(),id,input.body()));
    }

    @PutMapping("/conversations/{id}/end")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void end(@AuthenticationPrincipal ApiPrincipal user,@PathVariable UUID id) {
        contact.end(user.id(),id);
    }

    @GetMapping("/blocks")
    public List<Map<String,Object>> blocks(@AuthenticationPrincipal ApiPrincipal user,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return contact.blocks(user.id(),page,size);
    }

    @PutMapping("/blocks/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void block(@AuthenticationPrincipal ApiPrincipal user,@PathVariable UUID id,
            @RequestParam(defaultValue="true") boolean selected) {
        contact.block(user.id(),id,selected);
    }

    @GetMapping("/notifications")
    public Map<String,Object> notifications(@AuthenticationPrincipal ApiPrincipal user,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return contact.notifications(user.id(),page,size);
    }

    @GetMapping("/unread")
    public Map<String,Object> unread(@AuthenticationPrincipal ApiPrincipal user) {
        return contact.unread(user.id());
    }

    @PutMapping("/notifications/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void readNotifications(@AuthenticationPrincipal ApiPrincipal user,@RequestParam(required=false) UUID id) {
        contact.readNotifications(user.id(),id);
    }

    @PostMapping("/reports")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,UUID> report(@AuthenticationPrincipal ApiPrincipal user,@Valid @RequestBody CommunityInput.Report input) {
        return Map.of("id",moderation.report(user.id(),input));
    }

    @PostMapping("/documentation/{id}")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> document(@AuthenticationPrincipal ApiPrincipal user,@PathVariable UUID id,
            @RequestParam(defaultValue="false") boolean reply,@Valid @RequestBody EditDtos.SubmitRequest input) {
        return Map.of("id",moderation.document(user,id,reply,input),"status","PENDING");
    }

    private static Long viewer(ApiPrincipal user) {
        return user==null?null:user.id();
    }
}

