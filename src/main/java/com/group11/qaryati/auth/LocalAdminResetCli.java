package com.group11.qaryati.auth;

import com.group11.qaryati.locality.LocalityImportCli;
import jakarta.validation.Validation;
import java.io.Console;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;

/** Interactive local maintenance only. Admin passwords never use arguments, environment variables or redirected input. */
public final class LocalAdminResetCli {
    public static void main(String[] args) {
        try { execute(args); }
        catch(Exception failure) {
            String message=failure instanceof IllegalArgumentException ? failure.getMessage()
                    : failure instanceof org.springframework.web.server.ResponseStatusException
                        ? "Password must have at least 12 characters and at most 72 UTF-8 bytes"
                        : "Local Admin reset failed; no partial update was committed. Check local schema/connectivity and rerun preview";
            System.err.println(message); // Never print JDBC messages, credentials, hashes or exception stacks.
            System.exit(1);
        }
    }
    private static void execute(String[] args)throws Exception {
        Map<String,String> options=new HashMap<>();boolean apply=false,isolated=false;
        for(int i=0;i<args.length;i++) {
            if(args[i].equals("--apply")&&!apply)apply=true;
            else if(args[i].equals("--isolated")&&!isolated)isolated=true;
            else if(Set.of("--user-id","--current-email","--new-email","--expected-version").contains(args[i])&&i+1<args.length) {
                if(options.put(args[i],args[++i])!=null)throw bad("Repeated reset option");
            } else throw bad("Unknown/missing reset option; passwords are accepted only by the secure terminal prompt");
        }
        long id=number(options.get("--user-id"),true);
        long version=apply?number(options.get("--expected-version"),false):0;
        if(!options.containsKey("--current-email"))throw bad("Exact current Admin email is required");
        Console console=System.console();
        if(apply && (console==null || !console.isTerminal()))throw bad("Apply requires an interactive terminal with hidden password input; redirected input is refused");
        var jdbc=new JdbcTemplate(LocalityImportCli.localDataSource());
        if(isolated)verifyOwnedDatabase(jdbc);
        try(var factory=Validation.buildDefaultValidatorFactory()) {
            var service=new LocalAdminCredentials(jdbc,new SecurityConfig().passwordEncoder(),factory.getValidator());
            var target=new LocalAdminCredentials.Target(id,options.get("--current-email"),options.getOrDefault("--new-email","admin@gmail.com"));
            var before=service.preview(target);
            System.out.printf("Existing active ADMIN #%d: %s -> %s; version=%d%n",before.userId(),before.currentEmail(),before.newEmail(),before.version());
            if(!apply) {System.out.println("DRY RUN: no changes. Review this target and version before explicit -Apply.");return;}
            if(before.version()!=version)throw bad("Admin changed; rerun preview and review the current version");
            String confirmation=console.readLine("Type RESET %d to confirm this exact local account: ",id);
            if(!("RESET "+id).equals(confirmation))throw bad("Cancelled; no changes");
            char[] password=null,repeat=null;
            try {
                password=console.readPassword("New password (hidden, 12+ characters, max 72 UTF-8 bytes): ");
                repeat=console.readPassword("Repeat new password (hidden): ");
                if(password==null || repeat==null || !Arrays.equals(password,repeat))throw bad("Passwords do not match; no changes");
                var result=service.reset(target,version,password);
                System.out.printf("Updated existing ADMIN #%d to %s; version=%d. Sessions revoked and audit recorded. No account created.%n",result.userId(),result.currentEmail(),result.version());
            } finally {
                if(password!=null)Arrays.fill(password,'\0');
                if(repeat!=null)Arrays.fill(repeat,'\0');
            }
        }
    }
    private static long number(String value,boolean positive) {
        if(value==null || !value.matches("[0-9]{1,18}"))throw bad("A positive Admin ID and reviewed nonnegative version are required");
        long number=Long.parseLong(value);
        if(positive && number==0)throw bad("A positive Admin ID is required");
        return number;
    }
    private static void verifyOwnedDatabase(JdbcTemplate jdbc)throws Exception {
        String run=System.getenv("QARYATI_TEST_RUN_ID"),expected=System.getenv("QARYATI_TEST_DATA_DIR");
        if(run==null || !run.matches("[a-f0-9]{32}") || expected==null)throw bad("Missing owned test cluster identity");
        Path target=Path.of("target").toRealPath(),data=Path.of(expected).toRealPath();
        String actual=jdbc.queryForObject("SHOW data_directory",String.class);
        if(!data.startsWith(target) || !data.getFileName().toString().equals("data")
                || !data.getParent().getFileName().toString().equals("postgres-test-"+run)
                || !Files.readString(data.getParent().resolve("test-run.id")).trim().equals(run)
                || actual==null || !Path.of(actual).toRealPath().equals(data))throw bad("Refusing an unowned test database");
    }
    private static IllegalArgumentException bad(String text) {return new IllegalArgumentException(text);}
    private LocalAdminResetCli() { }
}
