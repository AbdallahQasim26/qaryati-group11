package com.group11.qaryati;

import com.group11.qaryati.auth.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import static org.assertj.core.api.Assertions.assertThat;

/** Real, independent committed transactions against the runner-owned cluster. */
@SpringBootTest
@EnabledIfEnvironmentVariable(named="QARYATI_TEST_DB_URL",matches="jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class AdminConcurrencyTests {
    @Autowired AdminService admins;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.transaction.support.TransactionTemplate transactions;
    private final List<Long> owned=new ArrayList<>();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p)throws Exception {QaryatiApplicationTests.database(p);}
    private ApiPrincipal user(String role) {
        String email=UUID.randomUUID()+"@admin-race.example.test";
        long id=jdbc.queryForObject("INSERT INTO app_users(email,display_name,password_hash,role) VALUES (?,'Synthetic admin race','unused-fixture-hash',?) RETURNING id",Long.class,email,role);
        owned.add(id);return new ApiPrincipal(id,email,role);
    }
    @AfterEach void cleanupOwnedFixturesOnly() {
        SecurityContextHolder.clearContext();
        for(long id:owned){
            jdbc.update("DELETE FROM user_account_changes WHERE user_id=? OR changed_by=?",id,id);
            jdbc.update("DELETE FROM user_role_changes WHERE user_id=? OR changed_by=?",id,id);
            jdbc.update("DELETE FROM auth_sessions WHERE user_id=?",id);
        }
        for(long id:owned)jdbc.update("DELETE FROM app_users WHERE id=?",id);
    }
    private int as(ApiPrincipal actor,Callable<?> action) throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(actor,null,List.of(new SimpleGrantedAuthority("ROLE_"+actor.role()))));
        try {action.call();return 200;}
        catch(ResponseStatusException ex){return ex.getStatusCode().value();}
        finally{SecurityContextHolder.clearContext();}
    }
    private List<Integer> race(Callable<Integer> a,Callable<Integer> b)throws Exception {
        var gate=new CyclicBarrier(2);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var first=pool.submit(()->{gate.await(5,TimeUnit.SECONDS);return a.call();});
            var second=pool.submit(()->{gate.await(5,TimeUnit.SECONDS);return b.call();});
            return List.of(first.get(15,TimeUnit.SECONDS),second.get(15,TimeUnit.SECONDS));
        }
    }
    @Test void administratorsCannotConcurrentlyDemoteEachOther()throws Exception {
        var a=user("ADMIN");var b=user("ADMIN");
        var result=race(()->as(a,()->admins.changeRole(b.id(),new AuthDtos.ChangeRoleRequest("VISITOR","Synthetic role review",0L),a)),
                ()->as(b,()->admins.changeRole(a.id(),new AuthDtos.ChangeRoleRequest("VISITOR","Synthetic role review",0L),b)));
        assertThat(result).containsExactlyInAnyOrder(200,403);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_users WHERE id IN (?,?) AND role='ADMIN' AND active",Long.class,a.id(),b.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_role_changes WHERE user_id IN (?,?)",Long.class,a.id(),b.id())).isEqualTo(1);
    }
    @Test void administratorsCannotConcurrentlyDeactivateEachOther()throws Exception {
        var a=user("ADMIN");var b=user("ADMIN");
        var result=race(()->as(a,()->admins.changeActive(b.id(),new AdminDtos.AccountChange(false,"Synthetic account review",0L),a)),
                ()->as(b,()->admins.changeActive(a.id(),new AdminDtos.AccountChange(false,"Synthetic account review",0L),b)));
        assertThat(result).containsExactlyInAnyOrder(200,403);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_users WHERE id IN (?,?) AND role='ADMIN' AND active",Long.class,a.id(),b.id())).isEqualTo(1);
    }
    @Test void competingRoleChangesToOneVersionCannotSilentlyOverwrite()throws Exception {
        var a=user("ADMIN");var b=user("ADMIN");var target=user("VISITOR");
        var result=race(()->as(a,()->admins.changeRole(target.id(),new AuthDtos.ChangeRoleRequest("EDITOR","Synthetic permission review",0L),a)),
                ()->as(b,()->admins.changeRole(target.id(),new AuthDtos.ChangeRoleRequest("VERIFIER","Synthetic permission review",0L),b)));
        assertThat(result).containsExactlyInAnyOrder(200,409);
        assertThat(jdbc.queryForObject("SELECT admin_version FROM app_users WHERE id=?",Long.class,target.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_role_changes WHERE user_id=?",Long.class,target.id())).isEqualTo(1);
    }
    @Test void concurrentAccountAndRoleChangesCommitOnlyTheWinningAudit()throws Exception {
        var admin=user("ADMIN");
        var target=user("VISITOR");
        var result=race(()->as(admin,()->admins.changeRole(target.id(),new AuthDtos.ChangeRoleRequest("EDITOR","Role review",0L),admin)),
                ()->as(admin,()->admins.changeActive(target.id(),new AdminDtos.AccountChange(false,"Account review",0L),admin)));
        assertThat(result).containsExactlyInAnyOrder(200,409);
        var account=jdbc.queryForMap("SELECT role,active,admin_version FROM app_users WHERE id=?",target.id());
        assertThat(account.get("admin_version")).isEqualTo(1L);
        boolean roleWon=result.getFirst()==200;
        assertThat(account).containsEntry("role",roleWon?"EDITOR":"VISITOR").containsEntry("active",roleWon);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_role_changes WHERE user_id=? AND changed_by=?",Integer.class,target.id(),admin.id()))
                .isEqualTo(roleWon?1:0);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_account_changes WHERE user_id=? AND changed_by=?",Integer.class,target.id(),admin.id()))
                .isEqualTo(roleWon?0:1);
    }

    @Test void overlappingLegacyRoleChangeCannotOverwriteACommittingRoleChange() throws Exception {
        var admin=user("ADMIN");
        var target=user("VISITOR");
        try (var pool=Executors.newSingleThreadExecutor()) {
            Future<Integer> waiting=transactions.execute(tx->{
                try {
                    as(admin,()->admins.changeRole(target.id(),new AuthDtos.ChangeRoleRequest("EDITOR","First decision",0L),admin));
                    var result=pool.submit(()->as(admin,()->admins.changeRole(target.id(),
                            new AuthDtos.ChangeRoleRequest("VERIFIER",null,null),admin)));
                    // Hold the first change uncommitted until PostgreSQL confirms the second is waiting.
                    long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
                    while (!jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM pg_locks WHERE locktype='advisory' AND objid=71311 AND NOT granted)",Boolean.class)) {
                        if (System.nanoTime()>deadline) throw new AssertionError("Second writer did not reach the admin lock");
                        Thread.sleep(20);
                    }
                    return result;
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            });
            assertThat(waiting.get(10,TimeUnit.SECONDS)).isEqualTo(409);
        }
        assertThat(jdbc.queryForObject("SELECT role FROM app_users WHERE id=?",String.class,target.id())).isEqualTo("EDITOR");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_role_changes WHERE user_id=?",Integer.class,target.id())).isOne();
    }
}
