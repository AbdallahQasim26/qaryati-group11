package com.group11.qaryati;

import com.group11.qaryati.auth.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import jakarta.servlet.http.Cookie;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc(print=org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@Transactional
@EnabledIfEnvironmentVariable(named="QARYATI_TEST_DB_URL",matches="jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class AdminDashboardTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AppUserRepository users;
    @Autowired SessionService sessions;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwords;
    @Autowired AdminDashboardService dashboard;
    @DynamicPropertySource static void database(DynamicPropertyRegistry p)throws Exception { QaryatiApplicationTests.database(p); }
    private AppUser user(String role) { return users.saveAndFlush(new AppUser(UUID.randomUUID()+"@admin.example.test","Synthetic admin "+UUID.randomUUID(),passwords.encode("Synthetic-password-2026"),role)); }
    private String token(AppUser user) { return sessions.issue(user).accessToken(); }
    private String auth(String token) { return "Bearer "+token; }
    private long contribution(AppUser editor,String status,Long village) {
        return jdbc.queryForObject("INSERT INTO edit_requests(editor_id,village_id,change_type,proposed_data,status) VALUES (?,?,'CREATE','{\"nameAr\":\"Synthetic locality\",\"governorate\":\"Synthetic\"}'::jsonb,?) RETURNING id",Long.class,editor.getId(),village,status);
    }

    @Test void everyAdministrationEndpointRejectsAnonymousAndNonAdminRoles()throws Exception {
        String[] endpoints={"/overview","/users","/contributions","/data-quality","/audit"};
        for(String endpoint:endpoints)mvc.perform(get("/api/v1/admin"+endpoint)).andExpect(status().isUnauthorized());
        for(String role:java.util.List.of("VISITOR","EDITOR","VERIFIER")){
            String credential=token(user(role));
            for(String endpoint:endpoints)mvc.perform(get("/api/v1/admin"+endpoint).header("Authorization",auth(credential))).andExpect(status().isForbidden());
            mvc.perform(patch("/api/v1/admin/users/1/active").header("Authorization",auth(credential)).contentType(APPLICATION_JSON).content("{\"active\":false,\"reason\":\"Test\",\"expectedVersion\":0}")).andExpect(status().isForbidden());
        }
    }
    @Test void overviewMatchesRealDatabaseAndNeverExposesCredentials()throws Exception {
        var admin=user("ADMIN");var editor=user("VISITOR");String credential=token(admin);
        contribution(editor,"PENDING",null);contribution(editor,"APPROVED",null);contribution(editor,"REJECTED",null);
        jdbc.update("UPDATE app_users SET active=false WHERE id=?",editor.getId());
        String body=mvc.perform(get("/api/v1/admin/overview").header("Authorization",auth(credential)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.users").value(jdbc.queryForObject("SELECT count(*) FROM app_users",Integer.class)))
            .andExpect(jsonPath("$.activeUsers").value(jdbc.queryForObject("SELECT count(*) FROM app_users WHERE active",Integer.class)))
            .andExpect(jsonPath("$.localities").value(jdbc.queryForObject("SELECT count(*) FROM villages",Integer.class)))
            .andExpect(jsonPath("$.pending").value(jdbc.queryForObject("SELECT count(*) FROM edit_requests WHERE status='PENDING'",Integer.class)))
            .andExpect(jsonPath("$.approved").value(jdbc.queryForObject("SELECT count(*) FROM edit_requests WHERE status='APPROVED'",Integer.class)))
            .andExpect(jsonPath("$.rejected").value(jdbc.queryForObject("SELECT count(*) FROM edit_requests WHERE status='REJECTED'",Integer.class)))
            .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("password",credential,"token_hash","proposed_data");
    }
    @Test void usersAreSearchableFilteredPaginatedAndWildcardsAreLiteral()throws Exception {
        String credential=token(user("ADMIN"));var target=user("EDITOR");
        mvc.perform(get("/api/v1/admin/users").param("q",target.getEmail().toUpperCase()).param("role","EDITOR").param("active","true").param("size","1").header("Authorization",auth(credential)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content[0].id").value(target.getId())).andExpect(jsonPath("$.content[0].version").value(0)).andExpect(jsonPath("$.last").value(true));
        mvc.perform(get("/api/v1/admin/users").param("q","%' OR true --").header("Authorization",auth(credential))).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/admin/users").param("page","1").param("size","1").header("Authorization",auth(credential))).andExpect(status().isOk()).andExpect(jsonPath("$.first").value(false));
    }
    @Test void trendUsesUtcSubmissionAndDecisionTimesAndIncludesQuietDays() throws Exception {
        var admin=user("ADMIN");
        var editor=user("VISITOR");
        String credential=auth(token(admin));
        jdbc.execute("SET LOCAL TIME ZONE 'Asia/Hebron'");
        var today=jdbc.queryForObject("SELECT (now() AT TIME ZONE 'UTC')::date",java.time.LocalDate.class);
        var start=today.minusDays(3).atStartOfDay().atOffset(java.time.ZoneOffset.UTC);
        long approved=contribution(editor,"APPROVED",null), rejected=contribution(editor,"REJECTED",null);
        jdbc.update("UPDATE edit_requests SET created_at=? WHERE id=?",start.minusSeconds(1),approved);
        jdbc.update("UPDATE edit_requests SET created_at=? WHERE id=?",start,rejected);
        jdbc.update("INSERT INTO edit_reviews(request_id,reviewer_id,decision,reviewed_at) VALUES (?,?,'APPROVED',?),(?,?,'REJECTED',?)",
                approved,admin.getId(),start.plusDays(3).minusSeconds(1),rejected,admin.getId(),start.plusDays(3));
        mvc.perform(get("/api/v1/admin/overview").param("days","4").header("Authorization",credential))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contributions").value(jdbc.queryForObject("SELECT count(*) FROM edit_requests",Integer.class)))
                .andExpect(jsonPath("$.moderationDecisions").value(jdbc.queryForObject("SELECT count(*) FROM edit_reviews",Integer.class)))
                .andExpect(jsonPath("$.dailyActivity.length()").value(4))
                .andExpect(jsonPath("$.dailyActivity[0].date").value(today.minusDays(3).toString()))
                .andExpect(jsonPath("$.dailyActivity[0].submitted").value(1))
                .andExpect(jsonPath("$.dailyActivity[0].rejected").value(0))
                .andExpect(jsonPath("$.dailyActivity[1].submitted").value(0))
                .andExpect(jsonPath("$.dailyActivity[1].approved").value(0))
                .andExpect(jsonPath("$.dailyActivity[1].rejected").value(0))
                .andExpect(jsonPath("$.dailyActivity[2].approved").value(1))
                .andExpect(jsonPath("$.dailyActivity[3].date").value(today.toString()))
                .andExpect(jsonPath("$.dailyActivity[3].rejected").value(1));
    }

    @Test void userAndContributionSortsBreakTiesAcrossPagesAndSearchLiteralText() throws Exception {
        String credential=auth(token(user("ADMIN")));
        var a=user("EDITOR");
        var b=user("EDITOR");
        String name="Synthetic %_! "+UUID.randomUUID();
        jdbc.update("UPDATE app_users SET display_name=? WHERE id IN (?,?)",name,a.getId(),b.getId());
        long first=contribution(a,"PENDING",null), second=contribution(b,"PENDING",null);
        contribution(a,"REJECTED",null);
        for (int page=0;page<2;page++) {
            mvc.perform(get("/api/v1/admin/users").param("q",name).param("sort","-displayName")
                    .param("size","1").param("page",""+page).header("Authorization",credential))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
                    .andExpect(jsonPath("$.content[0].id").value(page==0?b.getId():a.getId()));
            mvc.perform(get("/api/v1/admin/contributions").param("q",name).param("status","PENDING")
                    .param("sort","createdAt").param("size","1").param("page",""+page).header("Authorization",credential))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
                    .andExpect(jsonPath("$.content[0].id").value(page==0?first:second));
        }
        mvc.perform(get("/api/v1/admin/contributions").param("q",name.replace("%_!","XYZ"))
                .header("Authorization",credential)).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test void auditFiltersTargetAndSortsWithoutDisclosingResetIdentities() throws Exception {
        var admin=user("ADMIN");
        var target=user("VISITOR");
        String credential=auth(token(admin));
        String privateEmail="old-"+UUID.randomUUID()+"@example.test";
        jdbc.update("INSERT INTO admin_credential_changes(user_id,previous_email,new_email,previous_version,new_version) VALUES (?,?,?,0,1)",
                target.getId(),privateEmail,target.getEmail());
        mvc.perform(patch("/api/v1/admin/users/"+target.getId()+"/role").header("Authorization",credential)
                .contentType(APPLICATION_JSON).content("{\"role\":\"EDITOR\",\"reason\":\"Approved assignment\"}")).andExpect(status().isOk());
        for (int page=0;page<2;page++) {
            var body=mvc.perform(get("/api/v1/admin/audit").param("targetType","USER").param("targetId",""+target.getId())
                    .param("sort","action").param("size","1").param("page",""+page).header("Authorization",credential))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
                    .andExpect(jsonPath("$.content[0].action").value(page==0?"CREDENTIAL_RESET":"ROLE_CHANGED"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(body).doesNotContain(privateEmail,target.getEmail(),credential);
        }
        mvc.perform(get("/api/v1/admin/audit").param("q",privateEmail).header("Authorization",credential))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test void newFiltersUseTheSafeErrorEnvelopeAndRequireAdmin() throws Exception {
        String admin=auth(token(user("ADMIN"))), verifier=auth(token(user("VERIFIER")));
        for (String path:java.util.List.of("/overview?days=91","/overview?days=0","/overview?days=x",
                "/contributions?sort=email","/users?sort=-password_hash","/audit?targetType=SESSION",
                "/audit?targetId=-1","/audit?sort=actor_email","/contributions?q="+"x".repeat(201))) {
            mvc.perform(get("/api/v1/admin"+path).header("Authorization",admin)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400)).andExpect(jsonPath("$.message").isString());
            mvc.perform(get("/api/v1/admin"+path).header("Authorization",verifier)).andExpect(status().isForbidden());
        }
    }
    @Test void accountDeactivationIsAuditedAndRevokesCookieAndBearerSessionsAndLogin()throws Exception {
        var target=user("VISITOR");String credential=token(user("ADMIN")),old=token(target),other=token(target);
        mvc.perform(patch("/api/v1/admin/users/"+target.getId()+"/active").header("Authorization",auth(credential)).contentType(APPLICATION_JSON).content("{\"active\":false,\"reason\":\"Synthetic account review\",\"expectedVersion\":0}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false)).andExpect(jsonPath("$.version").value(1));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_account_changes WHERE user_id=? AND previous_active AND NOT new_active AND reason='Synthetic account review'",Integer.class,target.getId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auth_sessions WHERE user_id=?",Integer.class,target.getId())).isZero();
        mvc.perform(get("/api/v1/auth/me").header("Authorization",auth(old))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/auth/me").cookie(new Cookie("qaryati_session",other))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login").contentType(APPLICATION_JSON).content("{\"email\":\""+target.getEmail()+"\",\"password\":\"Synthetic-password-2026\"}")).andExpect(status().isUnauthorized());
        mvc.perform(patch("/api/v1/admin/users/"+target.getId()+"/active").header("Authorization",auth(credential)).contentType(APPLICATION_JSON).content("{\"active\":true,\"reason\":\"Synthetic reactivation\",\"expectedVersion\":1}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(true));
        mvc.perform(get("/api/v1/auth/me").header("Authorization",auth(old))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login").contentType(APPLICATION_JSON).content("{\"email\":\""+target.getEmail()+"\",\"password\":\"Synthetic-password-2026\"}")).andExpect(status().isOk());
    }
    @Test void cookieAdministrationRequiresCsrfHeaderAndSameOrigin()throws Exception {
        var admin=user("ADMIN");var target=user("VISITOR");var cookie=new Cookie("qaryati_session",token(admin));
        String body="{\"role\":\"EDITOR\",\"expectedVersion\":0}";
        mvc.perform(patch("/api/v1/admin/users/"+target.getId()+"/role").cookie(cookie).contentType(APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(patch("/api/v1/admin/users/"+target.getId()+"/role").cookie(cookie).header("X-Qaryati-Request","1").header("Origin","https://attacker.example").contentType(APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(patch("/api/v1/admin/users/"+target.getId()+"/role").cookie(cookie).header("X-Qaryati-Request","1").header("Origin","http://localhost").contentType(APPLICATION_JSON).content(body)).andExpect(status().isOk());
    }
    @Test void cookieAdministrationChecksTheOriginSchemeAndDocumentedHeaderValue() throws Exception {
        var target=user("VISITOR");
        var cookie=new Cookie("qaryati_session",token(user("ADMIN")));
        var url=java.net.URI.create("https://localhost:8443/api/v1/admin/users/"+target.getId()+"/role");
        String body="{\"role\":\"EDITOR\",\"expectedVersion\":0}";
        mvc.perform(patch(url).secure(true).cookie(cookie).contentType(APPLICATION_JSON).content(body)
                .header("Origin","http://localhost:8443").header("X-Qaryati-Request","1"))
                .andExpect(status().isForbidden());
        mvc.perform(patch(url).secure(true).cookie(cookie).contentType(APPLICATION_JSON).content(body)
                .header("Origin","https://localhost:8443").header("X-Qaryati-Request","0"))
                .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_role_changes WHERE user_id=?",Integer.class,target.getId())).isZero();
        mvc.perform(patch(url).secure(true).cookie(cookie).contentType(APPLICATION_JSON).content(body)
                .header("Origin","https://localhost:8443").header("X-Qaryati-Request","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
    }

    @Test void roleAndAccountChangesRejectStaleVersionsAndSelfRemoval()throws Exception {
        var admin=user("ADMIN");var target=user("VISITOR");String credential=token(admin);
        mvc.perform(patch("/api/v1/admin/users/"+target.getId()+"/role").header("Authorization",auth(credential)).contentType(APPLICATION_JSON).content("{\"role\":\"EDITOR\",\"reason\":\"Synthetic permission review\",\"expectedVersion\":0}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        mvc.perform(patch("/api/v1/admin/users/"+target.getId()+"/role").header("Authorization",auth(credential)).contentType(APPLICATION_JSON).content("{\"role\":\"ADMIN\",\"expectedVersion\":0}"))
            .andExpect(status().isConflict());
        mvc.perform(patch("/api/v1/admin/users/"+target.getId()+"/active").header("Authorization",auth(credential)).contentType(APPLICATION_JSON).content("{\"active\":false,\"reason\":\"stale\",\"expectedVersion\":0}"))
            .andExpect(status().isConflict());
        mvc.perform(patch("/api/v1/admin/users/"+admin.getId()+"/role").header("Authorization",auth(credential)).contentType(APPLICATION_JSON).content("{\"role\":\"VISITOR\"}")) .andExpect(status().isBadRequest());
        mvc.perform(patch("/api/v1/admin/users/"+admin.getId()+"/active").header("Authorization",auth(credential)).contentType(APPLICATION_JSON).content("{\"active\":false,\"reason\":\"self\",\"expectedVersion\":0}")) .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_role_changes WHERE user_id=?",Integer.class,target.getId())).isEqualTo(1);
    }
    @Test void invalidOperationsAndUnknownTargetsDoNotWriteAudit()throws Exception {
        String credential=token(user("ADMIN"));var target=user("VISITOR");
        for(String body:java.util.List.of("{\"active\":false,\"reason\":\" \u0020\",\"expectedVersion\":0}","{\"active\":false,\"reason\":\"Reason\"}","{\"active\":null,\"reason\":\"Reason\",\"expectedVersion\":0}"))
            mvc.perform(patch("/api/v1/admin/users/"+target.getId()+"/active").header("Authorization",auth(credential)).contentType(APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        mvc.perform(patch("/api/v1/admin/users/9223372036854775807/active").header("Authorization",auth(credential)).contentType(APPLICATION_JSON).content("{\"active\":false,\"reason\":\"Reason\",\"expectedVersion\":0}")).andExpect(status().isNotFound());
        for(String path:java.util.List.of("/users?role=OWNER","/users?size=101","/users?page=-1","/audit?action=DELETE_ALL","/data-quality?issue=UNKNOWN","/contributions?status=DRAFT","/contributions?villageId=0"))
            mvc.perform(get("/api/v1/admin"+path).header("Authorization",auth(credential))).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_account_changes WHERE user_id=?",Integer.class,target.getId())).isZero();
    }
    @Test void contributionFiltersAreBoundToRealVillageAndContributorAndPreserveReviewRules()throws Exception {
        var admin=user("ADMIN");var editor=user("VISITOR");String credential=token(admin);
        long village=jdbc.queryForObject("SELECT min(id) FROM villages",Long.class),request=contribution(editor,"PENDING",village);
        contribution(editor,"REJECTED",village);contribution(user("VISITOR"),"PENDING",village);
        mvc.perform(get("/api/v1/admin/contributions").header("Authorization",auth(credential)).param("status","PENDING").param("villageId",""+village).param("contributorId",""+editor.getId()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content[0].id").value(request));
        mvc.perform(get("/api/v1/edit-requests/"+request).header("Authorization",auth(credential))).andExpect(status().isOk()).andExpect(jsonPath("$.request.editorId").value(editor.getId()));
        mvc.perform(post("/api/v1/edit-requests/"+request+"/review").header("Authorization",auth(credential)).contentType(APPLICATION_JSON).content("{\"decision\":\"APPROVED\",\"comment\":\" \"}")).andExpect(status().isBadRequest());
        long own=contribution(admin,"PENDING",null);
        mvc.perform(post("/api/v1/edit-requests/"+own+"/review").header("Authorization",auth(credential)).contentType(APPLICATION_JSON).content("{\"decision\":\"REJECTED\",\"comment\":\"Synthetic reason\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/edit-requests/"+request+"/review").header("Authorization",auth(credential)).contentType(APPLICATION_JSON).content("{\"decision\":\"REJECTED\",\"comment\":\"Synthetic missing evidence\"}")).andExpect(status().isOk());
        mvc.perform(post("/api/v1/edit-requests/"+request+"/review").header("Authorization",auth(credential)).contentType(APPLICATION_JSON).content("{\"decision\":\"REJECTED\",\"comment\":\"Repeat\"}")).andExpect(status().isConflict());
        mvc.perform(get("/api/v1/admin/audit").header("Authorization",auth(credential)).param("q","Synthetic missing evidence").param("action","REJECTED").param("actorId",""+admin.getId()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content[0].targetId").value(request));
    }
    @Test void dataQualityFlagsIncompleteUnsourcedUnverifiedAndQualifiedDuplicatesWithoutMutation()throws Exception {
        String credential=token(user("ADMIN")),name="Synthetic quality "+UUID.randomUUID();
        String englishName=name+" English";
        long id=jdbc.queryForObject("INSERT INTO villages(name_ar,name_en,governorate,latitude,longitude) VALUES (?,?,'Synthetic A',31,35) RETURNING id",Long.class,name,englishName);
        jdbc.update("INSERT INTO villages(name_ar,governorate) VALUES (?,'Synthetic A'),(?,'Synthetic B')",name,name);
        String before=jdbc.queryForObject("SELECT to_jsonb(v)::text FROM villages v WHERE id=?",String.class,id);
        mvc.perform(get("/api/v1/admin/data-quality").header("Authorization",auth(credential)).param("q",name))
            .andExpect(status().isOk()).andExpect(jsonPath("$.records.totalElements").value(3)).andExpect(jsonPath("$.possibleDuplicates").value(2))
            .andExpect(jsonPath("$.records.content[0].nameEn").value(englishName))
            .andExpect(jsonPath("$.records.content[0].incomplete").value(true)).andExpect(jsonPath("$.records.content[0].missingEvidence").value(true)).andExpect(jsonPath("$.records.content[0].unverifiedLocation").value(true));
        assertThat(jdbc.queryForObject("SELECT to_jsonb(v)::text FROM villages v WHERE id=?",String.class,id)).isEqualTo(before);
    }
    @Test void inactiveOrDemotedPrincipalCannotUseStaleServiceAuthorities() {
        var admin=user("ADMIN");var principal=new ApiPrincipal(admin.getId(),admin.getEmail(),"ADMIN");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal,null,java.util.List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        try {
            jdbc.update("UPDATE app_users SET active=false WHERE id=?",admin.getId());
            assertThatThrownBy(()->dashboard.overview(7)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class).hasMessageContaining("403");
        } finally { SecurityContextHolder.clearContext(); }
    }
}
