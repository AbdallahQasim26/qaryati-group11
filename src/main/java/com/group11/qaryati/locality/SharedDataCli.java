package com.group11.qaryati.locality;

import java.nio.file.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;

/** Routed through the existing locality CLI and its loopback-only connection guard. */
final class SharedDataCli {
    static void execute(String[] args)throws Exception {
        if(args.length==0||!Set.of("export","validate","import","photos").contains(args[0]))throw SharedDataCodec.bad("Expected shared export, validate, import or photos");
        String action=args[0];Map<String,String> options=new HashMap<>();boolean apply=false;
        for(int i=1;i<args.length;i++){
            if(args[i].equals("--apply"))apply=true;
            else if(Set.of("--file","--report","--approve-sha256").contains(args[i])&&i+1<args.length){if(options.put(args[i],args[++i])!=null)throw SharedDataCodec.bad("Repeated shared option");}
            else throw SharedDataCodec.bad("Unknown/missing shared option");
        }
        if(!options.containsKey("--file")||!options.containsKey("--report")||apply&&!Set.of("import","photos").contains(action))
            throw SharedDataCodec.bad("File/report required; apply is only valid for import or photos");
        Path file=Path.of(options.get("--file")).toAbsolutePath().normalize(),report=Path.of(options.get("--report")).toAbsolutePath().normalize();
        if(!file.toString().toLowerCase(Locale.ROOT).endsWith(".json")||file.equals(report)||Files.exists(file)&&Files.exists(report)&&Files.isSameFile(file,report))throw SharedDataCodec.bad("Use distinct dataset/report JSON paths");
        var codec=new SharedDataCodec();SharedDataset.Report result;
        if(action.equals("export")){
            SharedDataset previous=Files.exists(file)?codec.parse(read(file)):null;
            byte[] bytes=service().exportData(previous);
            write(file,bytes);result=new SharedDataset.Report(LocalityImporter.sha256(bytes),false,true,List.of());
            System.out.println("Exported public rows only; synchronization identities/history checkpointed. Public records unchanged.");
        } else {
            byte[] bytes=read(file);codec.parse(bytes);
            if(action.equals("validate")){
                result=new SharedDataset.Report(LocalityImporter.sha256(bytes),false,true,List.of());
                System.out.println("Validated offline: no database connection or mutation.");
            } else {
                result=action.equals("photos") ? service().importPhotos(bytes,apply,options.get("--approve-sha256"))
                        : service().importData(bytes,apply,options.get("--approve-sha256"));
                System.out.println(apply&&result.applied()?"Imported public data in one transaction.":"DRY RUN / CONFLICT: public data unchanged.");
            }
        }
        write(report,(codec.json(result)+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        System.out.println("SHA-256: "+result.datasetSha256()+"; ready="+result.ready()+"; changes="+result.changes().size());
        if(!result.ready())System.exit(2);
    }
    private static SharedDataService service()throws Exception {
        var source=LocalityImportCli.localDataSource();var jdbc=new JdbcTemplate(source);
        if("1".equals(System.getenv("QARYATI_SHARE_ISOLATED"))){
            String run=System.getenv("QARYATI_TEST_RUN_ID"),expected=System.getenv("QARYATI_TEST_DATA_DIR");
            if(run==null||!run.matches("[a-f0-9]{32}")||expected==null)throw SharedDataCodec.bad("Missing owned test cluster identity");
            Path target=Path.of("target").toRealPath(),data=Path.of(expected).toRealPath();
            if(!data.startsWith(target)||!data.getFileName().toString().equals("data")||!data.getParent().getFileName().toString().equals("postgres-test-"+run)
                || !Files.readString(data.getParent().resolve("test-run.id")).trim().equals(run)
                || !Path.of(jdbc.queryForObject("SHOW data_directory",String.class)).toRealPath().equals(data))throw SharedDataCodec.bad("Refusing an unowned test database");
        }
        return new SharedDataService(jdbc);
    }
    private static byte[] read(Path path)throws Exception {if(Files.size(path)>SharedDataCodec.MAX_BYTES)throw SharedDataCodec.bad("Shared dataset exceeds 50 MB");return Files.readAllBytes(path);}
    private static void write(Path path,byte[] bytes)throws Exception {
        Files.createDirectories(path.getParent());Path temporary=Files.createTempFile(path.getParent(),".qaryati-share-",".tmp");
        try {Files.write(temporary,bytes);Files.move(temporary,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
        finally {Files.deleteIfExists(temporary);}
    }
    private SharedDataCli() { }
}
