package com.group11.qaryati;

import com.group11.qaryati.auth.*;
import jakarta.validation.Validator;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** No outer transaction: maintenance owns real commits/rollbacks against the verified disposable server. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc(print=org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@EnabledIfEnvironmentVariable(named="QARYATI_TEST_DB_URL",matches="jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class LocalAdminCredentialsTests {
    private static final String OLD="Synthetic-old-password-2026",NEW="Synthetic-new-password-2026";
    @Autowired JdbcTemplate jdbc;
    @Autowired AppUserRepository users;
    @Autowired PasswordEncoder passwords;
    @Autowired SessionService sessions;
    @Autowired Validator validator;
    @Autowired MockMvc mvc;
    private final List<Long> owned=new ArrayList<>();
    private LocalAdminCredentials tool;
    @DynamicPropertySource static void database(DynamicPropertyRegistry properties)throws Exception {QaryatiApplicationTests.database(properties);}
    @BeforeEach void setup() {tool=new LocalAdminCredentials(jdbc,passwords,validator);}
    private AppUser user(String role) {
        var user=users.saveAndFlush(new AppUser(UUID.randomUUID()+"@reset.example.test","Synthetic local recovery",passwords.encode(OLD),role));
        owned.add(user.getId());return user;
    }
    private LocalAdminCredentials.Target target(AppUser user) {return new LocalAdminCredentials.Target(user.getId(),user.getEmail(),"admin@gmail.com");}
    private LocalAdminCredentials.Preview reset(LocalAdminCredentials.Target target,long version,String value) {
        char[] secret=value.toCharArray();
        try{return tool.reset(target,version,secret);}finally{Arrays.fill(secret,'\0');}
    }
    private Map<String,Object> snapshot(AppUser user) {return jdbc.queryForMap("SELECT id,email,display_name,role,active,admin_version,password_hash,created_at FROM app_users WHERE id=?",user.getId());}
    @AfterEach void cleanupOnlyOwnedFixtures() {
        for(long id:owned) {
            jdbc.update("DELETE FROM edit_reviews WHERE request_id IN (SELECT id FROM edit_requests WHERE editor_id=?) OR reviewer_id=?",id,id);
            jdbc.update("DELETE FROM edit_requests WHERE editor_id=?",id);
            jdbc.update("DELETE FROM admin_credential_changes WHERE user_id=?",id);
            jdbc.update("DELETE FROM user_account_changes WHERE user_id=? OR changed_by=?",id,id);
            jdbc.update("DELETE FROM user_role_changes WHERE user_id=? OR changed_by=?",id,id);
            jdbc.update("DELETE FROM auth_sessions WHERE user_id=?",id);
        }
        for(long id:owned)jdbc.update("DELETE FROM app_users WHERE id=?",id);
    }

    @Test void previewDoesNotMutateAccountSessionsOrAudit() {
        var admin=user("ADMIN");String token=sessions.issue(admin).accessToken();var before=snapshot(admin);
        var preview=tool.preview(target(admin));
        assertThat(preview.userId()).isEqualTo(admin.getId());assertThat(preview.newEmail()).isEqualTo("admin@gmail.com");assertThat(preview.version()).isZero();
        assertThat(snapshot(admin)).isEqualTo(before);assertThat(sessions.findUser(token)).isPresent();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_credential_changes WHERE user_id=?",Long.class,admin.getId())).isZero();
    }

    @Test void resetPreservesIdentityHistoryAndPermissionsAndRequiresNewLogin()throws Exception {
        var admin=user("ADMIN");String oldToken=sessions.issue(admin).accessToken(),second=sessions.issue(admin).accessToken();
        long request=jdbc.queryForObject("INSERT INTO edit_requests(editor_id,change_type,proposed_data) VALUES (?,'CREATE','{}'::jsonb) RETURNING id",Long.class,admin.getId());
        jdbc.update("INSERT INTO user_role_changes(user_id,changed_by,previous_role,new_role,reason) VALUES (?,?,'EDITOR','ADMIN','Synthetic prior audit')",admin.getId(),admin.getId());
        var before=snapshot(admin);long usersBefore=jdbc.queryForObject("SELECT count(*) FROM app_users",Long.class);
        var after=reset(target(admin),tool.preview(target(admin)).version(),NEW);
        assertThat(after.currentEmail()).isEqualTo("admin@gmail.com");assertThat(after.version()).isEqualTo(1);
        var stored=snapshot(admin);assertThat(stored).containsEntry("id",admin.getId()).containsEntry("role","ADMIN").containsEntry("active",true).containsEntry("display_name",before.get("display_name")).containsEntry("created_at",before.get("created_at"));
        assertThat(passwords.matches(NEW,(String)stored.get("password_hash"))).isTrue();assertThat(passwords.matches(OLD,(String)stored.get("password_hash"))).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_users",Long.class)).isEqualTo(usersBefore);
        assertThat(jdbc.queryForObject("SELECT editor_id FROM edit_requests WHERE id=?",Long.class,request)).isEqualTo(admin.getId());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_role_changes WHERE user_id=? AND reason='Synthetic prior audit'",Long.class,admin.getId())).isEqualTo(1);
        assertThat(sessions.findUser(oldToken)).isEmpty();assertThat(sessions.findUser(second)).isEmpty();
        mvc.perform(get("/api/v1/admin/users").header("Authorization","Bearer "+oldToken)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login").contentType(APPLICATION_JSON).content("{\"email\":\""+admin.getEmail()+"\",\"password\":\""+NEW+"\"}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login").contentType(APPLICATION_JSON).content("{\"email\":\"admin@gmail.com\",\"password\":\""+OLD+"\"}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login").contentType(APPLICATION_JSON).content("{\"email\":\"admin@gmail.com\",\"password\":\""+NEW+"\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.user.id").value(admin.getId())).andExpect(jsonPath("$.user.role").value("ADMIN"));
        var audit=jdbc.queryForMap("SELECT to_jsonb(a)::text AS value FROM admin_credential_changes a WHERE user_id=?",admin.getId());
        assertThat(audit.get("value").toString()).contains("admin@gmail.com",admin.getEmail()).doesNotContain(OLD,NEW,"password_hash",oldToken);
        String reviewer=sessions.issue(user("ADMIN")).accessToken();
        mvc.perform(get("/api/v1/admin/audit").param("action","CREDENTIAL_RESET").param("q","admin@gmail.com").header("Authorization","Bearer "+reviewer))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content[0].targetId").value(admin.getId()));
    }

    @Test void existingCaseInsensitiveEmailCannotBeTakenFromAnotherAccount() {
        var admin=user("ADMIN");var visitor=user("VISITOR");var before=snapshot(admin);
        var target=new LocalAdminCredentials.Target(admin.getId(),admin.getEmail(),visitor.getEmail().toUpperCase(Locale.ROOT));
        assertThatThrownBy(()->reset(target,0,NEW)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("another account");
        assertThat(snapshot(admin)).isEqualTo(before);assertThat(snapshot(visitor)).containsEntry("role","VISITOR");
    }

    @Test void wrongIdentityNonAdminInactiveAndMissingAccountsAreNeverCreatedOrPromoted() {
        var admin=user("ADMIN");var visitor=user("VISITOR");var before=snapshot(admin);
        for(var selected:List.of(new LocalAdminCredentials.Target(admin.getId(),visitor.getEmail(),"admin@gmail.com"),target(visitor),new LocalAdminCredentials.Target(Long.MAX_VALUE,admin.getEmail(),"admin@gmail.com")))
            assertThatThrownBy(()->reset(selected,0,NEW)).isInstanceOf(IllegalArgumentException.class);
        jdbc.update("UPDATE app_users SET active=false WHERE id=?",admin.getId());
        assertThatThrownBy(()->reset(target(admin),0,NEW)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("active Admin");
        assertThat(snapshot(admin)).containsEntry("email",before.get("email")).containsEntry("password_hash",before.get("password_hash")).containsEntry("active",false);
        assertThat(snapshot(visitor)).containsEntry("role","VISITOR");
    }

    @Test void passwordPolicyAndEmailValidationRunBeforeAnyMutation() {
        var admin=user("ADMIN");var before=snapshot(admin);
        for(String invalid:List.of("short"," ".repeat(12),"ع".repeat(37),"a".repeat(73)))
            assertThatThrownBy(()->reset(target(admin),0,invalid)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        for(String email:List.of("not-an-email","user@example.test\nBCC:someone@example.test","a".repeat(255)+"@example.test"))
            assertThatThrownBy(()->reset(new LocalAdminCredentials.Target(admin.getId(),admin.getEmail(),email),0,NEW)).isInstanceOf(IllegalArgumentException.class);
        assertThat(snapshot(admin)).isEqualTo(before);
        assertThat(reset(new LocalAdminCredentials.Target(admin.getId(),admin.getEmail(),admin.getEmail()),0,"ع".repeat(36)).version()).isEqualTo(1);
    }

    @Test void replayAndStalePreviewCannotOverwriteACompletedReset() {
        var admin=user("ADMIN");reset(target(admin),0,NEW);var before=snapshot(admin);
        assertThatThrownBy(()->reset(target(admin),0,"Synthetic-another-password")).isInstanceOf(IllegalArgumentException.class);
        var current=new LocalAdminCredentials.Target(admin.getId(),"admin@gmail.com","admin@gmail.com");
        assertThatThrownBy(()->reset(current,0,"Synthetic-another-password")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("changed");
        assertThat(snapshot(admin)).isEqualTo(before);assertThat(tool.preview(current).version()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_credential_changes WHERE user_id=?",Long.class,admin.getId())).isEqualTo(1);
    }

    @Test void finalAuditFailureRollsBackEmailHashVersionAndSessionRevocation() {
        var admin=user("ADMIN");String token=sessions.issue(admin).accessToken();var before=snapshot(admin);
        // Deliberately inconsistent, owned fixture forces the final unique audit insert to fail.
        jdbc.update("INSERT INTO admin_credential_changes(user_id,previous_email,new_email,previous_version,new_version) VALUES (?,?,?,0,1)",admin.getId(),admin.getEmail(),admin.getEmail());
        assertThatThrownBy(()->reset(target(admin),0,NEW)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(snapshot(admin)).isEqualTo(before);assertThat(sessions.findUser(token)).isPresent();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_credential_changes WHERE user_id=?",Long.class,admin.getId())).isEqualTo(1);
    }

    @Test void concurrentResetsRequireASeparateFreshReviewedVersion()throws Exception {
        var admin=user("ADMIN");var selected=new LocalAdminCredentials.Target(admin.getId(),admin.getEmail(),admin.getEmail());var gate=new CyclicBarrier(2);
        try(var pool=Executors.newFixedThreadPool(2)) {
            Callable<String> first=()->concurrent(selected,NEW,gate),second=()->concurrent(selected,"Synthetic-competing-password",gate);
            var a=pool.submit(first);var b=pool.submit(second);
            assertThat(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder("UPDATED","REFUSED");
        }
        assertThat(snapshot(admin)).containsEntry("admin_version",1L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_credential_changes WHERE user_id=?",Long.class,admin.getId())).isEqualTo(1);
    }
    private String concurrent(LocalAdminCredentials.Target selected,String password,CyclicBarrier gate)throws Exception {
        gate.await(5,TimeUnit.SECONDS);try{reset(selected,0,password);return "UPDATED";}catch(IllegalArgumentException conflict){return "REFUSED";}
    }

    @Test void cliPreviewUsesOnlyTheOwnedClusterAndHeadlessApplyRefusesSecrets()throws Exception {
        var admin=user("ADMIN");var before=snapshot(admin);
        var preview=cli(List.of("--user-id",admin.getId().toString(),"--current-email",admin.getEmail(),"--isolated"),System.getenv("QARYATI_TEST_DB_URL"));
        assertThat(preview.exit()).isZero();assertThat(preview.output()).contains("DRY RUN","admin@gmail.com","version=0").doesNotContain(OLD,NEW);
        var headless=cli(List.of("--apply","--user-id",admin.getId().toString(),"--current-email",admin.getEmail(),"--expected-version","0","--isolated"),System.getenv("QARYATI_TEST_DB_URL"));
        assertThat(headless.exit()).isEqualTo(1);assertThat(headless.output()).contains("interactive terminal");
        var argument=cli(List.of("--password","synthetic-secret-must-not-be-echoed"),System.getenv("QARYATI_TEST_DB_URL"));
        assertThat(argument.exit()).isEqualTo(1);assertThat(argument.output()).doesNotContain("synthetic-secret-must-not-be-echoed");
        assertThat(snapshot(admin)).isEqualTo(before);
    }

    @Test void cliRejectsRemoteTargetsBeforeAnyDatabaseConnection()throws Exception {
        var admin=user("ADMIN");var remote=cli(List.of("--user-id",admin.getId().toString(),"--current-email",admin.getEmail()),"jdbc:postgresql://remote.example.invalid:5432/qaryati");
        assertThat(remote.exit()).isEqualTo(1);assertThat(remote.output()).contains("loopback").doesNotContain("synthetic-db-secret","remote.example.invalid");
    }

    @Test void powershellDefaultIsAReadOnlyPreviewAndNoResetEndpointIsExposed()throws Exception {
        var admin=user("ADMIN");var before=snapshot(admin);
        Path classpath=Files.createTempFile(Path.of("target"),"admin-reset-classpath-",".txt");Files.writeString(classpath,System.getProperty("java.class.path"));
        var command=List.of("powershell.exe","-NoProfile","-NonInteractive","-ExecutionPolicy","Bypass","-File","scripts/reset-local-admin.ps1","-Isolated","-UseExistingClasses","-ClasspathFile",classpath.toAbsolutePath().toString(),"-UserId",admin.getId().toString(),"-CurrentEmail",admin.getEmail());
        var result=process(command,System.getenv("QARYATI_TEST_DB_URL"));
        assertThat(result.exit()).isZero();assertThat(result.output()).contains("DRY RUN","admin@gmail.com");assertThat(snapshot(admin)).isEqualTo(before);
        mvc.perform(post("/api/v1/admin/users/"+admin.getId()+"/password").header("Authorization","Bearer "+sessions.issue(admin).accessToken()).contentType(APPLICATION_JSON).content("{}")).andExpect(status().isNotFound());
    }
    private record ProcessResult(int exit,String output) { }
    private ProcessResult cli(List<String> options,String database)throws Exception {
        var args=new ArrayList<>(List.of(Path.of(System.getProperty("java.home"),"bin","java.exe").toString(),"-cp",System.getProperty("java.class.path"),"com.group11.qaryati.auth.LocalAdminResetCli"));args.addAll(options);return process(args,database);
    }
    private ProcessResult process(List<String> args,String database)throws Exception {
        Path log=Files.createTempFile(Path.of("target"),"admin-reset-cli-",".log");var builder=new ProcessBuilder(args).redirectErrorStream(true).redirectOutput(log.toFile());
        var env=builder.environment();env.put("DB_URL",database);env.put("DB_USER","qaryati_test");env.put("DB_PASSWORD",database.contains("remote.example")?"synthetic-db-secret":"");
        for(String key:List.of("JAVA_TOOL_OPTIONS","JDK_JAVA_OPTIONS","_JAVA_OPTIONS"))env.remove(key);
        var child=builder.start();if(!child.waitFor(30,TimeUnit.SECONDS)){child.destroyForcibly();throw new AssertionError("Local reset command timed out");}
        return new ProcessResult(child.exitValue(),Files.readString(log));
    }
}
