package com.group11.qaryati;

import java.util.Map;
import java.util.UUID;

import com.group11.qaryati.auth.AppUser;
import com.group11.qaryati.auth.AppUserRepository;
import com.group11.qaryati.auth.SessionService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc(print=org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@Transactional
@EnabledIfEnvironmentVariable(named="QARYATI_TEST_DB_URL", matches="jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class LocalityCommunityTests {
    private static final String COMMUNITY="/api/v1/community";
    private final JsonMapper json=JsonMapper.builder().build();
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AppUserRepository users;
    @Autowired SessionService sessions;
    @Autowired PasswordEncoder encoder;
    private String author,helper,stranger,admin,authorEmail;
    private long village;

    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) throws Exception {
        QaryatiApplicationTests.database(properties);
    }

    @BeforeEach void fixture() {
        village=jdbc.queryForObject("INSERT INTO villages(name_ar,name_en,governorate) VALUES ('مجتمع اختبار','Community fixture','Test') RETURNING id",Long.class);
        authorEmail="community-"+UUID.randomUUID()+"@example.test";
        author=user(authorEmail,"VISITOR");
        helper=user("helper-"+UUID.randomUUID()+"@example.test","VISITOR");
        stranger=user("stranger-"+UUID.randomUUID()+"@example.test","VISITOR");
        admin=user("admin-"+UUID.randomUUID()+"@example.test","ADMIN");
    }

    private String user(String email,String role) {
        var user=new AppUser(email,"Synthetic member","unused-fixture",role);
        return sessions.issue(users.saveAndFlush(user)).accessToken();
    }

    private ResultActions call(String method,String path,String token,Object body) throws Exception {
        var builder=request(org.springframework.http.HttpMethod.valueOf(method),
            path.startsWith("/api/")?path:COMMUNITY+path);
        if(token!=null)builder.header("Authorization","Bearer "+token);
        if(body!=null)builder.contentType(APPLICATION_JSON).content(json.writeValueAsString(body));
        return mvc.perform(builder);
    }

    private String create(String path,String token,Object body) throws Exception {
        var result=call("POST",path,token,body).andExpect(status().isCreated()).andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(),"$.id");
    }

    private void join(String token) throws Exception {
        call("PUT","/localities/"+village+"/membership",token,null).andExpect(status().isNoContent());
    }

    private Map<String,Object> post(String kind) {
        return Map.of("kind",kind,"category","HISTORY","title","Synthetic title","body","<img src=x onerror=synthetic>");
    }

    @Test void discoverAndProfilesKeepPrivateAssociationsOutOfPublicResponses() throws Exception {
        call("GET","/localities?name=Community",null,null).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].members").value(0)).andExpect(jsonPath("$[0].user_id").doesNotExist());
        call("GET","/me",author,null).andExpect(jsonPath("$.allow_contact").value(false))
            .andExpect(jsonPath("$.show_residence").value(false));
        call("PUT","/me",author,Map.of("originId",village,"residenceId",village)).andExpect(status().isNoContent());
        call("GET","/localities/"+village,null,null).andExpect(jsonPath("$.members").value(0));
        call("GET","/me",null,null).andExpect(status().isUnauthorized());
        join(author);
        call("PUT","/localities/1/membership",author,null).andExpect(status().isNoContent());
        call("GET","/localities?joined=true",author,null).andExpect(jsonPath("$.length()").value(2));
        call("DELETE","/localities/"+village+"/membership",author,null).andExpect(status().isNoContent());
        call("GET","/localities/"+village,null,null).andExpect(jsonPath("$.members").value(0));
    }

    @Test void questionsRespectOwnershipHelpfulSelectionAndModeration() throws Exception {
        join(author);
        join(helper);
        call("PUT","/me",author,Map.of("notifications",true)).andExpect(status().isNoContent());
        call("POST","/localities/"+village+"/posts",stranger,post("QUESTION")).andExpect(status().isNotFound());
        String id=create("/localities/"+village+"/posts",author,post("QUESTION"));
        String path="/posts/"+id;
        call("GET","/posts?village="+village,null,null).andExpect(jsonPath("$[0].body").value("<img src=x onerror=synthetic>"))
            .andExpect(jsonPath("$[0].author_id").doesNotExist()).andExpect(jsonPath("$[0].email").doesNotExist());
        call("PUT",path,helper,post("QUESTION")).andExpect(status().isNotFound());
        String reply=create(path+"/replies",helper,Map.of("body","Synthetic answer"));
        call("GET","/notifications",author,null).andExpect(jsonPath("$.items[0].kind").value("ANSWER"));
        call("GET","/notifications",helper,null).andExpect(jsonPath("$.unread").value(0));
        call("PUT",path+"/replies/"+reply+"/helpful",helper,null).andExpect(status().isNotFound());
        call("PUT",path+"/replies/"+reply+"/helpful",author,null).andExpect(status().isNoContent());
        call("GET","/posts?village="+village,null,null).andExpect(jsonPath("$[0].resolved").value(true));
        call("PUT",path+"/reaction",helper,null).andExpect(status().isNoContent());
        call("PUT",path+"/reaction",helper,null).andExpect(status().isNoContent());
        call("GET","/posts?village="+village,helper,null).andExpect(jsonPath("$[0].reactions").value(1))
            .andExpect(jsonPath("$[0].reacted").value(true));
        Map<String,String> report=Map.of("kind","POST","target",id,"reason","MISLEADING");
        String ticket=create("/reports",helper,report);
        assertThat(create("/reports",helper,report)).isEqualTo(ticket);
        String moderation="/api/v1/admin/community/reports/";
        call("POST",moderation+ticket+"/inspection",helper,null).andExpect(status().isForbidden());
        call("POST",moderation+ticket+"/inspection",admin,null).andExpect(jsonPath("$.evidence[0].title").value("Synthetic title"));
        call("POST",moderation+ticket+"/decision",admin,Map.of("decision","HIDDEN","reason","Synthetic moderation"))
            .andExpect(status().isNoContent());
        call("GET",path+"/replies",null,null).andExpect(jsonPath("$.length()").value(0));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM community_report_access WHERE report_id=?::uuid",Long.class,ticket)).isEqualTo(1);
    }

    @Test void contactRequiresConsentAndOnlyParticipantsCanReadOrSend() throws Exception {
        join(author);
        call("PUT","/me",author,Map.of("volunteer",true,"originId",village)).andExpect(status().isNoContent());
        call("PUT","/localities/"+village+"/ambassador",author,Map.of("expertise","History","languages","Arabic","introduction","Synthetic","available",true))
            .andExpect(status().isNoContent());
        var result=call("GET","/localities/"+village+"/ambassadors",null,null)
            .andExpect(jsonPath("$[0].origin_ar").isEmpty()).andExpect(jsonPath("$[0].accepts_contact").value(false))
            .andExpect(jsonPath("$[0].email").doesNotExist()).andReturn();
        String recipient=JsonPath.read(result.getResponse().getContentAsString(),"$[0].public_id");
        var contact=Map.of("recipient",recipient,"villageId",village,"topic","History","introduction","Synthetic");
        call("POST","/contacts",helper,contact).andExpect(status().isNotFound());
        call("PUT","/me",author,Map.of("volunteer",true,"allowContact",true)).andExpect(status().isNoContent());
        String id=create("/contacts",helper,contact);
        String chat="/conversations/"+id+"/messages";
        call("POST","/contacts",helper,contact).andExpect(status().isConflict());
        call("POST",chat,helper,Map.of("body","Before consent")).andExpect(status().isNotFound());
        call("PUT","/contacts/"+id+"?decision=ACCEPTED",helper,null).andExpect(status().isNotFound());
        call("PUT","/contacts/"+id+"?decision=ACCEPTED",author,null).andExpect(status().isNoContent());
        call("PUT","/contacts/"+id+"?decision=ACCEPTED",author,null).andExpect(status().isNoContent());
        String msg=create(chat,helper,Map.of("body","Private synthetic fixture"));
        call("GET",chat,stranger,null).andExpect(status().isNotFound());
        call("GET",chat,author,null).andExpect(jsonPath("$[0].body").value("Private synthetic fixture"));
        call("POST","/reports",stranger,Map.of("kind","MESSAGE","target",msg,"reason","OTHER")).andExpect(status().isNotFound());
        create("/reports",author,Map.of("kind","MESSAGE","target",msg,"reason","OTHER"));
        call("PUT","/blocks/"+recipient,helper,null).andExpect(status().isNoContent());
        call("POST",chat,author,Map.of("body","After blocking")).andExpect(status().isNotFound());
        call("POST","/contacts",helper,contact).andExpect(status().isNotFound());
    }

    @Test void disabledAccountsAndUnsafeInputCannotParticipate() throws Exception {
        join(author);
        call("POST","/localities/"+village+"/posts",author,Map.of("kind","MEMORY","category","HISTORY","title"," ","body","A"))
            .andExpect(status().isBadRequest());
        call("GET","/posts?size=51",null,null).andExpect(status().isBadRequest());
        jdbc.update("UPDATE app_users SET active=false WHERE email=?",authorEmail);
        call("POST","/localities/"+village+"/posts",author,post("MEMORY")).andExpect(status().isUnauthorized());
    }

    @Test void identityIsPrivateByDefaultAndPublicationRequiresTwoDistinctOptIns() throws Exception {
        join(author);
        call("GET","/identity",null,null).andExpect(status().isUnauthorized());
        var input=new java.util.HashMap<String,Object>(Map.of("displayName","Synthetic identity","username","synthetic_profile",
            "avatar","OLIVE","cover","GROVE","publicMembership",true,"connections",java.util.List.of(village),
            "rootsDescription","Private roots","website","https://example.test"));
        call("PUT","/identity",author,input).andExpect(status().isNoContent());
        var own=call("GET","/identity",author,null).andExpect(jsonPath("$.connections[0].id").value(village)).andReturn();
        String uuid=JsonPath.read(own.getResponse().getContentAsString(),"$.public_id");
        String profile="/profiles/"+uuid;
        String members="/localities/"+village+"/members";
        call("GET",profile,null,null).andExpect(status().isNotFound());
        call("GET",members,null,null).andExpect(jsonPath("$").isEmpty());
        input.put("publicProfile",true);
        call("PUT","/identity",author,input).andExpect(status().isNoContent());
        call("GET",members,null,null).andExpect(jsonPath("$[0].public_id").value(uuid));
        call("GET",profile,null,null).andExpect(status().isOk()).andExpect(jsonPath("$.username").value("synthetic_profile"))
            .andExpect(jsonPath("$.roots_description").isEmpty()).andExpect(jsonPath("$.email").doesNotExist())
            .andExpect(jsonPath("$.connections").doesNotExist()).andExpect(jsonPath("$.sessions").doesNotExist());
        call("PUT","/identity",helper,input).andExpect(status().isConflict());
    }

    @Test void identityRejectsUnsafeLinksAndAvatarValuesAndRequiresCookieCsrf() throws Exception {
        var input=new java.util.HashMap<String,Object>(Map.of("displayName","Synthetic identity","avatar","OLIVE",
                "cover","GROVE","connections",java.util.List.of(),"website","javascript:alert(1)"));
        call("PUT","/identity",author,input).andExpect(status().isBadRequest());
        input.remove("website");
        input.put("avatar","https://example.test/unsafe.svg");
        call("PUT","/identity",author,input).andExpect(status().isBadRequest());
        mvc.perform(request(org.springframework.http.HttpMethod.PUT,COMMUNITY+"/identity")
             .cookie(new jakarta.servlet.http.Cookie("qaryati_session",author)).contentType(APPLICATION_JSON)
             .content(json.writeValueAsString(input))).andExpect(status().isForbidden());
    }

    @Test void passwordChangeRevokesEverySessionAndOldCredentials() throws Exception {
        String original="test-original-password";
        String changed="test-changed-password";
        String email="password-"+UUID.randomUUID()+"@example.test";
        var owner=users.saveAndFlush(new AppUser(email,"Password fixture",encoder.encode(original),"VISITOR"));
        String firstSession=sessions.issue(owner).accessToken();
        String otherSession=sessions.issue(owner).accessToken();
        var endpoint="/api/v1/auth/password";
        call("POST",endpoint,firstSession,Map.of("currentPassword","incorrect","newPassword",changed)).andExpect(status().isUnauthorized());
        call("GET","/identity",otherSession,null).andExpect(status().isOk());
        call("POST",endpoint,firstSession,Map.of("currentPassword",original,"newPassword",changed)).andExpect(status().isNoContent());
        call("GET","/identity",firstSession,null).andExpect(status().isUnauthorized());
        call("GET","/identity",otherSession,null).andExpect(status().isUnauthorized());
        call("POST","/api/v1/auth/login",null,Map.of("email",email,"password",original)).andExpect(status().isUnauthorized());
        call("POST","/api/v1/auth/login",null,Map.of("email",email,"password",changed)).andExpect(status().isOk());
    }

    @Test void ambassadorApprovalRequiresAdministratorAndClearsOnMaterialEdit() throws Exception {
        join(author);
        call("PUT","/me",author,Map.of("volunteer",true)).andExpect(status().isNoContent());
        var volunteer="/localities/"+village+"/ambassador";
        var input=Map.of("expertise","History","languages","Arabic","introduction","Synthetic","available",true);
        call("PUT",volunteer,author,input).andExpect(status().isNoContent());
        var listing=call("GET",volunteer+"s",null,null).andExpect(jsonPath("$[0].approved").value(false)).andReturn();
        String uuid=JsonPath.read(listing.getResponse().getContentAsString(),"$[0].public_id");
        String approve="/api/v1/admin/community/ambassadors/"+village+"/"+uuid+"?approved=true";
        call("PUT",approve,author,null).andExpect(status().isForbidden());
        call("PUT",approve,admin,null).andExpect(status().isNoContent());
        call("GET",volunteer+"s",null,null).andExpect(jsonPath("$[0].approved").value(true));
        call("PUT",volunteer,author,Map.of("expertise","New biographical details","languages","Arabic","introduction","Synthetic","available",true))
                .andExpect(status().isNoContent());
        call("GET",volunteer+"s",null,null).andExpect(jsonPath("$[0].approved").value(false));
    }
}

