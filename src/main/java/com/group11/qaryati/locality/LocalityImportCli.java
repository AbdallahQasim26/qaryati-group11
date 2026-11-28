package com.group11.qaryati.locality;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.json.JsonMapper;

/** No Spring context, web server, bootstrap account, or automatic migration on preview. */
public final class LocalityImportCli {
    public static void main(String[] args) {
        try {
            if(args.length>0&&args[0].equals("--shared"))SharedDataCli.execute(Arrays.copyOfRange(args,1,args.length));
            else execute(args);
        }
        catch(Exception e) {
            // JDBC/driver exception messages can contain URLs. Do not print credentials or stacks.
            System.err.println("Import failed: "+(e instanceof IllegalArgumentException || e instanceof IllegalStateException
                    ? e.getMessage() : e.getClass().getSimpleName()+"; check local connectivity/input and rerun preview"));
            System.exit(1);
        }
    }
    private static void execute(String[] args) throws Exception {
        Map<String,String> options=new HashMap<>(); boolean apply=false,migrate=false,candidates=false;
        for(int i=0;i<args.length;i++) {
            if(args[i].equals("--apply")) apply=true;
            else if(args[i].equals("--migrate")) migrate=true;
            else if(args[i].equals("--candidate-preview")) candidates=true;
            else if(Set.of("--file","--report","--approve-sha256").contains(args[i]) && i+1<args.length) options.put(args[i],args[++i]);
            else throw new IllegalArgumentException("Unknown/missing argument");
        }
        if(!options.containsKey("--file") || !options.containsKey("--report")) throw new IllegalArgumentException("--file and --report required");
        Path input=Path.of(options.get("--file"));
        if(Files.size(input)>25_000_000) throw new IllegalArgumentException("Dataset exceeds 25 MB");
        byte[] bytes=Files.readAllBytes(input);
        if(candidates && (apply || migrate)) throw new IllegalArgumentException("Candidate preview never applies or migrates data");
        if(apply && !LocalityImporter.sha256(bytes).equals(options.get("--approve-sha256"))) throw new IllegalArgumentException("Apply requires the reviewed dataset SHA-256");
        if(migrate && !apply) throw new IllegalArgumentException("--migrate requires explicit approved --apply");
        var ds=localDataSource();
        var importer=new LocalityImporter(new JdbcTemplate(ds),LocalDate.now(ZoneId.of("Asia/Hebron")));
        // Always plan and write the review report before any migration or mutation.
        var preview=candidates ? importer.previewCandidates(bytes) : importer.run(bytes,false,null);
        Path report=Path.of(options.get("--report")).toAbsolutePath(); Files.createDirectories(report.getParent());
        var mapper=JsonMapper.builder().build();
        Files.writeString(report,mapper.writerWithDefaultPrettyPrinter().writeValueAsString(preview));
        if(apply) {
            if(!preview.ready()) throw new IllegalArgumentException("Resolve preview validation/manual-review issues first");
            if(migrate) {
                var flyway=Flyway.configure().dataSource(ds).target("9").load();
                var pending=flyway.info().pending();
                if(Arrays.stream(pending).anyMatch(m->!m.getVersion().toString().equals("9"))) throw new IllegalStateException("Only V9 may be pending; initialize the application schema separately");
                flyway.migrate();
            }
            var result=importer.run(bytes,true,options.get("--approve-sha256"));
            Files.writeString(report,mapper.writerWithDefaultPrettyPrinter().writeValueAsString(result));
            System.out.println("Applied transactionally. Review report: "+report);
        } else System.out.println((candidates ? "CANDIDATE PREVIEW: independent approval still required. "
                : "DRY RUN: no database writes. ")+"Review report: "+report);
        System.out.println("SHA-256: "+preview.datasetSha256()+"; processed="+preview.processed()+"; new="+preview.newLocalities()+"; matched="+preview.matchedLocalities()+"; review="+preview.ambiguousMatches()+"; invalid="+preview.validationErrors());
        if(!preview.ready()) System.exit(2);
    }

    public static DriverManagerDataSource localDataSource() {
        String url=System.getenv("DB_URL");
        if(url==null || !url.matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1|\\[::1\\]):[0-9]+/[A-Za-z0-9_]+"))
            throw new IllegalArgumentException("Only explicit loopback PostgreSQL targets without URL parameters are permitted");
        URI uri=URI.create(url.substring(5));
        System.out.println("Local target: "+uri.getHost()+":"+uri.getPort()+uri.getPath());
        return new DriverManagerDataSource(url,Objects.requireNonNull(System.getenv("DB_USER")),Objects.toString(System.getenv("DB_PASSWORD"),""));
    }
}
