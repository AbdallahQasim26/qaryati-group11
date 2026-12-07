package com.group11.qaryati;

import com.group11.qaryati.auth.AppUser;
import com.group11.qaryati.auth.AppUserRepository;
import com.group11.qaryati.auth.SessionService;
import com.jayway.jsonpath.JsonPath;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc(print=org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@Transactional
@EnabledIfEnvironmentVariable(named="QARYATI_TEST_DB_URL",matches="jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class ManagedPhotoTests {
    private static final String UPLOAD="/api/v1/photo-submissions";
    private static final String ADMIN="/api/v1/admin/photos";
    private static final String CATALOG="/api/v1/villages";
    private static final Map<String,Object> METADATA = Map.of(
            "titleAr","صورة تجريبية", "titleEn","Synthetic photo","captionAr","وصف تجريبي","captionEn","Synthetic description",
            "photographer","Synthetic photographer","context","MODERN_LOCALITY","rights","OWN_WORK","license","CC_BY_4",
            "takenFrom","2020-01-01");
    private final JsonMapper json=JsonMapper.builder().build();
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AppUserRepository users;
    @Autowired SessionService sessions;
    private long village;
    private String contributor, other, admin, adminAuthor;

    @DynamicPropertySource static void database(DynamicPropertyRegistry properties)throws Exception { QaryatiApplicationTests.database(properties); }

    @BeforeEach void fixture() {
        village=jdbc.queryForObject("INSERT INTO villages(name_ar,name_en,governorate) VALUES ('صورة اختبار','Photo fixture','Nablus') RETURNING id",Long.class);
        contributor=token("VISITOR"); other=token("VISITOR"); admin=token("ADMIN"); adminAuthor=token("ADMIN");
    }

    private String token(String role) {
        return sessions.issue(users.saveAndFlush(new AppUser(UUID.randomUUID()+"@example.test","Photo fixture","unused",role))).accessToken();
    }

    private ResultActions upload(String auth,Map<String,Object> metadata,byte[] bytes,boolean cookie) throws Exception {
        var request=multipart(UPLOAD).file(new MockMultipartFile("image","ignored.png","image/png",bytes))
                .file(new MockMultipartFile("metadata","metadata.json","application/json",json.writeValueAsBytes(metadata)))
                .param("villageId",String.valueOf(village));
        if (auth!=null && cookie) request.cookie(new jakarta.servlet.http.Cookie("qaryati_session",auth));
        else if (auth!=null) request.header("Authorization","Bearer "+auth);
        return mvc.perform(request);
    }

    private ResultActions postJson(String path,String auth,Object payload) throws Exception {
        return mvc.perform(post(path).header("Authorization","Bearer "+auth).contentType(APPLICATION_JSON)
                .content(json.writeValueAsBytes(payload)));
    }

    private byte[] picture(int color) throws Exception {
        var image=new BufferedImage(900,450,BufferedImage.TYPE_INT_RGB);
        var graphics=image.createGraphics();
        try {
            graphics.setColor(new java.awt.Color(color)); graphics.fillRect(0,0,900,450);
        } finally { graphics.dispose(); }
        var buffer=new ByteArrayOutputStream(); ImageIO.write(image,"PNG",buffer); return buffer.toByteArray();
    }

    private String submit(String user,int color) throws Exception {
        return JsonPath.read(upload(user,METADATA,picture(color),false).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(),"$.id");
    }

    private String image(String id) { return CATALOG+"/photo-assets/"+id+"/thumb.jpg"; }
    private String gallery() { return CATALOG+"/"+village+"/photos"; }
    private String preview(String id) { return UPLOAD+"/"+id+"/preview.jpg"; }
    private Map<String,Object> decision(boolean approve,boolean cover) {
        return Map.of("approved",approve,"verified",approve,"coverEligible",cover,"reason","Synthetic review decision");
    }
    private ResultActions action(String id,String action) throws Exception {
        return postJson(ADMIN+"/localities/"+village+"/action",admin,Map.of("managedId",id,"action",action,
                "displayOrder",5,"reason","Synthetic management decision"));
    }

    @Test void privateUntilIndependentApprovalWithCachedPublicImageAndNoPrivateMetadata() throws Exception {
        String id=submit(adminAuthor,0xc7a46a);
        mvc.perform(get(image(id))).andExpect(status().isNotFound());
        mvc.perform(get(gallery())).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(preview(id)).header("Authorization","Bearer "+other)).andExpect(status().isNotFound());
        mvc.perform(get(preview(id)).header("Authorization","Bearer "+adminAuthor)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store"));
        postJson(ADMIN+"/"+id+"/decision",adminAuthor,decision(true,true)).andExpect(status().isForbidden());
        postJson(ADMIN+"/"+id+"/decision",contributor,decision(true,true)).andExpect(status().isForbidden());
        postJson(ADMIN+"/"+id+"/decision",admin,decision(true,true)).andExpect(status().isNoContent());
        var response=mvc.perform(get(image(id))).andExpect(status().isOk()).andExpect(content().contentType("image/jpeg"))
                .andExpect(header().string("X-Content-Type-Options","nosniff")).andReturn().getResponse();
        assertThat(ImageIO.read(new java.io.ByteArrayInputStream(response.getContentAsByteArray())).getWidth()).isEqualTo(360);
        mvc.perform(get(image(id)).header("If-None-Match",response.getHeader("ETag"))).andExpect(status().isNotModified());
        mvc.perform(get(gallery())).andExpect(status().isOk()).andExpect(jsonPath("$[0].primaryCover").value(true))
                .andExpect(jsonPath("$[0].captionEn").value("Synthetic description")).andExpect(jsonPath("$[0].contributorId").doesNotExist());
        mvc.perform(get(ADMIN+"/summary").header("Authorization","Bearer "+admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.published").isNumber());
        mvc.perform(get(ADMIN).param("missingCover","true").header("Authorization","Bearer "+admin)).andExpect(status().isOk());
    }

    @Test void rejectCorrectRepeatCoverReorderArchiveAndRestore() throws Exception {
        String id=submit(contributor,0x283c2d);
        upload(contributor,METADATA,picture(0x283c2d),false).andExpect(status().isConflict());
        postJson(ADMIN+"/"+id+"/decision",admin,decision(false,false)).andExpect(status().isNoContent());
        mvc.perform(get(image(id))).andExpect(status().isNotFound());
        mvc.perform(get(UPLOAD+"/"+id).header("Authorization","Bearer "+contributor)).andExpect(status().isOk())
                .andExpect(jsonPath("$.history[0].reason").value("Synthetic review decision"));
        var corrected=new java.util.HashMap<>(METADATA); corrected.put("titleEn","Corrected title");
        var resent=postJson(UPLOAD+"/"+id+"/resubmit?villageId="+village,contributor,corrected)
                .andExpect(status().isCreated()).andReturn().getResponse();
        String revision=JsonPath.read(resent.getContentAsString(),"$.id");
        postJson(ADMIN+"/"+revision+"/decision",admin,decision(true,true)).andExpect(status().isNoContent());
        String rival=submit(contributor,0x788557);
        postJson(ADMIN+"/"+rival+"/decision",admin,decision(true,true)).andExpect(status().isNoContent());
        action(revision,"COVER").andExpect(status().isNoContent());
        action(rival,"COVER").andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM locality_photo_covers WHERE village_id=?",Long.class,village)).isEqualTo(1);
        mvc.perform(get(CATALOG+"/photo-covers").param("ids",String.valueOf(village)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].photoId").value(rival));
        action(revision,"REORDER").andExpect(status().isNoContent());
        mvc.perform(get(gallery())).andExpect(status().isOk()).andExpect(jsonPath("$[0].photoId").value(revision));
        action(rival,"ARCHIVE").andExpect(status().isNoContent());
        mvc.perform(get(image(rival))).andExpect(status().isNotFound());
        action(rival,"RESTORE").andExpect(status().isNoContent());
        mvc.perform(get(image(rival))).andExpect(status().isOk());
        action(rival,"NO_COVER").andExpect(status().isNoContent());
        action(rival,"COVER").andExpect(status().isConflict());
        var fix=postJson(UPLOAD+"/"+revision+"/correction?villageId="+village,other,corrected)
                .andExpect(status().isCreated()).andReturn().getResponse();
        String replacement=JsonPath.read(fix.getContentAsString(),"$.id");
        postJson(ADMIN+"/"+replacement+"/decision",admin,decision(true,true)).andExpect(status().isNoContent());
        mvc.perform(get(image(revision))).andExpect(status().isNotFound());
        mvc.perform(get(image(replacement))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM community_notifications WHERE kind='MODERATION' AND user_id IN (SELECT contributor_id FROM locality_photo_submissions WHERE id IN (?::uuid,?::uuid,?::uuid,?::uuid))",
                Long.class,id,revision,rival,replacement)).isEqualTo(4);
    }

    @Test void authorizationCsrfPayloadValidationAndWarCoverGuard() throws Exception {
        upload(null,METADATA,picture(0x283c2d),false).andExpect(status().isUnauthorized());
        upload(contributor,METADATA,picture(0x283c2d),true).andExpect(status().isForbidden());
        upload(contributor,METADATA,"<svg><script/></svg>".getBytes(java.nio.charset.StandardCharsets.UTF_8),false)
                .andExpect(status().isBadRequest());
        upload(contributor,METADATA,new byte[4_000_001],false).andExpect(status().isContentTooLarge());
        var bad=new java.util.HashMap<>(METADATA); bad.put("sourceUrl","javascript:alert(1)");
        upload(contributor,bad,picture(0x283c2d),false).andExpect(status().isBadRequest());
        var war=new java.util.HashMap<>(METADATA); war.put("context","CONFLICT_DOCUMENTATION");
        String id=JsonPath.read(upload(contributor,war,picture(0x283c2d),false).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(),"$.id");
        postJson(ADMIN+"/"+id+"/decision",admin,decision(true,true)).andExpect(status().isBadRequest());
        postJson(ADMIN+"/"+id+"/decision",admin,decision(true,false)).andExpect(status().isNoContent());
        mvc.perform(get(gallery())).andExpect(status().isOk()).andExpect(jsonPath("$[0].coverEligible").value(false));
        mvc.perform(get(CATALOG+"/photo-covers").param("ids",String.valueOf(village)))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }
}