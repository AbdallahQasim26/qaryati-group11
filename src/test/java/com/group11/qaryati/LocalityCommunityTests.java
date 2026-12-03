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
        call("POST","/localities/"+village+"/posts",author,post("MEMORY")).andExpect(status().isForbidden());
    }
}

