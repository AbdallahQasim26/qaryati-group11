package com.group11.qaryati.community;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.group11.qaryati.auth.ApiPrincipal;
import com.group11.qaryati.common.exception.ValidationException;
import com.group11.qaryati.review.EditDtos;
import com.group11.qaryati.review.EditRequestService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.group11.qaryati.community.CommunityStore.*;

@Service
public class CommunityModerationService {
    private final CommunityStore db;
    private final CommunityService community;
    private final EditRequestService contributions;

    CommunityModerationService(CommunityStore db, CommunityService community, EditRequestService contributions) {
        this.db=db;
        this.community=community;
        this.contributions=contributions;
    }

    @Transactional
    public UUID report(long user,CommunityInput.Report input) {
        db.active(user);
        db.rate(user,"reports",12);
        UUID target=input.target();
        switch(input.kind()) {
            case POST -> community.visiblePost(target);
            case REPLY -> db.one("""
                SELECT r.id FROM community_replies r JOIN community_posts p ON p.id=r.post_id
                JOIN app_users a ON a.id=r.author_id JOIN app_users u ON u.id=p.author_id
                WHERE r.id=? AND NOT r.hidden AND NOT p.hidden AND a.active AND u.active
                """,target);
            case CONTACT -> db.one("SELECT id FROM community_contacts WHERE id=? AND ? IN (requester_id,recipient_id)",target,user);
            case MESSAGE -> db.one("""
                SELECT m.id FROM community_messages m JOIN community_contacts c ON c.id=m.conversation_id
                WHERE m.id=? AND ? IN (c.requester_id,c.recipient_id)
                """,target,user);
        }
        return db.id("""
            INSERT INTO community_reports(reporter_id,kind,target,reason) VALUES (?,?,?,?)
            ON CONFLICT (reporter_id,kind,target) DO UPDATE SET target=excluded.target RETURNING id
            """,user,input.kind().name(),target,input.reason().name());
    }

    public List<Map<String,Object>> queue(boolean reviewed,int page,int size) {
        return db.page("""
            SELECT id,kind,reason,decision,decision_reason,created_at,decided_at
            FROM community_reports WHERE (decision IS NOT NULL)=? ORDER BY created_at DESC,id DESC
            """,page,size,reviewed);
    }

    @Transactional
    public Map<String,Object> inspect(ApiPrincipal admin,UUID report) {
        admin(admin);
        var row=db.one("SELECT kind,target FROM community_reports WHERE id=? AND decision IS NULL",report);
        db.rate(admin.id(),"report_access",100);
        db.sql.update("INSERT INTO community_report_access(report_id,admin_id) VALUES (?,?)",report,admin.id());
        Object target=row.get("target");
        var evidence=switch(CommunityInput.ReportKind.valueOf((String)row.get("kind"))) {
            case POST -> db.sql.queryForList("SELECT title,body FROM community_posts WHERE id=?",target);
            case REPLY -> db.sql.queryForList("SELECT body FROM community_replies WHERE id=?",target);
            case CONTACT -> db.sql.queryForList("SELECT topic,introduction AS body FROM community_contacts WHERE id=?",target);
            case MESSAGE -> db.sql.queryForList("SELECT body FROM community_messages WHERE id=?",target);
        };
        return Map.of("evidence",evidence);
    }

    @Transactional
    public void decide(ApiPrincipal admin,UUID report,CommunityInput.Moderation input) {
        admin(admin);
        var row=db.one("SELECT kind,target,reporter_id FROM community_reports WHERE id=? AND decision IS NULL FOR UPDATE",report);
        if(input.decision()==CommunityInput.ModerationDecision.HIDDEN) {
            switch((String)row.get("kind")) {
                case "POST" -> db.sql.update("UPDATE community_posts SET hidden=true WHERE id=?",row.get("target"));
                case "REPLY" -> db.sql.update("UPDATE community_replies SET hidden=true,helpful=false WHERE id=?",row.get("target"));
                default -> throw new ValidationException("Only public content can be hidden");
            }
        }
        db.sql.update("""
            UPDATE community_reports SET decision=?,decision_reason=?,moderator_id=?,decided_at=now() WHERE id=?
            """,input.decision().name(),input.reason(),admin.id(),report);
        db.notify((long)row.get("reporter_id"),"MODERATION");
    }

    private void admin(ApiPrincipal principal) {
        db.one("SELECT id FROM app_users WHERE id=? AND active AND role='ADMIN' FOR UPDATE",principal.id());
    }

    @Transactional
    public long document(ApiPrincipal author,UUID target,boolean reply,EditDtos.SubmitRequest request) {
        db.active(author.id());
        var source=reply?db.one("""
            SELECT p.village_id,r.author_id FROM community_replies r JOIN community_posts p ON p.id=r.post_id
            JOIN app_users u ON u.id=p.author_id
            WHERE r.id=? AND NOT r.hidden AND NOT p.hidden AND u.active FOR UPDATE OF p,r
            """,target):community.visiblePost(target);
        if((long)source.get("author_id")!=author.id()) throw missing();
        if(request.fact()==null || request.evidence()==null || !source.get("village_id").equals(request.villageId())) {
            throw new ValidationException("Use this locality and attach evidence for the proposed fact");
        }
        db.rate(author.id(),"documentation",10);
        String kind=reply?"REPLY":"POST";
        if(!db.sql.queryForList("""
            SELECT p.request_id FROM community_documentation p JOIN edit_requests e ON e.id=p.request_id
            WHERE p.kind=? AND p.target=? AND e.status IN ('PENDING','APPROVED')
            """,kind,target).isEmpty()) throw conflict("Documentation already submitted");
        long id=contributions.submit(request,author);
        db.sql.update("INSERT INTO community_documentation(request_id,kind,target) VALUES (?,?,?)",id,kind,target);
        return id;
    }
}

