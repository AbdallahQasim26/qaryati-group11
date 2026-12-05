package com.group11.qaryati.config;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.TransformedResource;

@Configuration(proxyBeanMethods = false)
public class StaticAssetConfiguration implements WebMvcConfigurer {
    private static final String STATIC = "classpath:/static/";
    private static final Pattern ASSET_REFERENCE = Pattern.compile(
            "(\\b(?:src|href)\\s*=\\s*['\"])(/(?:css|js)/)");
    private final String assetPrefix;

    public StaticAssetConfiguration(ResourcePatternResolver resources) throws IOException {
        // One revision for the code and its relative dependencies (fonts, map libraries and icons).
        var assets = new TreeMap<String, Resource>();
        for (String directory : new String[]{"css", "js"}) {
            Resource[] files = resources.getResources(STATIC + directory + "/**/*");
            if (files.length == 0) throw new IOException("Missing packaged static directory: " + directory);
            for (Resource file : files) {
                if (!file.isReadable()) continue;
                String path = file.getURL().getPath();
                assets.put(path.substring(path.lastIndexOf("/static/") + "/static/".length()), file);
            }
        }
        var revision = sha256();
        for (var entry : assets.entrySet()) {
            revision.update(entry.getKey().getBytes(StandardCharsets.UTF_8));
            revision.update((byte) 0);
            revision.update(sha256().digest(entry.getValue().getContentAsByteArray()));
        }
        assetPrefix = "/assets/" + HexFormat.of().formatHex(revision.digest());
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // The welcome route forwards to index.html and uses the same handler.
        registry.addResourceHandler("/*.html").addResourceLocations(STATIC)
                .setCacheControl(CacheControl.noCache())
                .setUseLastModified(false)
                .setEtagGenerator(StaticAssetConfiguration::etag)
                .resourceChain(true)
                .addTransformer((request, resource, chain) -> {
                    var original = chain.transform(request, resource);
                    String html = original.getContentAsString(StandardCharsets.UTF_8);
                    String versioned = ASSET_REFERENCE.matcher(html).replaceAll("$1" + assetPrefix + "$2");
                    return new TransformedResource(original, versioned.getBytes(StandardCharsets.UTF_8));
                });

        for (String directory : new String[]{"css", "js"}) {
            String location = STATIC + directory + "/";
            registry.addResourceHandler(assetPrefix + "/" + directory + "/**").addResourceLocations(location)
                    .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                    .setUseLastModified(false);
            // Old documents and direct links may still ask for the original URLs.
            registry.addResourceHandler("/" + directory + "/**").addResourceLocations(location)
                    .setCacheControl(CacheControl.noCache()).setUseLastModified(false);
        }
        registry.addResourceHandler("/images/**").addResourceLocations(STATIC + "images/")
                .setCacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePublic());
    }

    private static String etag(Resource resource) {
        try {
            return "\"" + HexFormat.of().formatHex(sha256().digest(resource.getContentAsByteArray())) + "\"";
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
