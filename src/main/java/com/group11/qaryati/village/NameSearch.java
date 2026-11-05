package com.group11.qaryati.village;

import java.text.Normalizer;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Search spelling rules mirror V12 qaryati_search_normalize, never identity merging. */
public final class NameSearch {
    private NameSearch() { }

    public static String clean(String value, int maximum, String field) {
        String result=value==null?"":value.replace("\u0000","").trim();
        if(result.length()>maximum) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,field+" is too long (maximum "+maximum+")");
        return result;
    }

    public static String normalize(String value) {
        return Normalizer.normalize(value,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replaceAll("[أإآٱ]","ا").replace('ى','ي').replace('ة','ه')
                .replaceAll("[ـًٌٍَُِّْٰ\u200B-\u200F\uFEFF]","")
                .replaceAll("\\s+"," ").trim();
    }

    public static String pattern(String value,String match) {
        String normalized=normalize(value);
        // An input made solely of marks must not turn into an unfiltered search.
        if(!value.isEmpty() && normalized.isEmpty()) normalized="\uFFFF";
        String escaped=normalized.replace("!","!!").replace("%","!%").replace("_","!_");
        return switch(match) {
            case "EXACT" -> escaped;
            case "PREFIX" -> escaped+"%";
            case "CONTAINS" -> "%"+escaped+"%";
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid match mode (EXACT, PREFIX, CONTAINS)");
        };
    }
}
