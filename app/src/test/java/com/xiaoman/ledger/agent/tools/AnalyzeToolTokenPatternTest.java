package com.xiaoman.ledger.agent.tools;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;

/**
 * Regression guard for the placeholder token pattern: Android's ICU regex
 * rejects an unescaped '}' that the JVM tolerates, so both a compile-time
 * string check and runtime extraction behaviour are covered here.
 */
public class AnalyzeToolTokenPatternTest {

    @Test
    public void tokenPatternEscapesClosingBracesForIcu() throws Exception {
        Pattern token = tokenPattern();
        assertTrue("closing braces must be escaped for Android ICU regex",
                token.pattern().contains("\\}\\}"));
    }

    @Test
    public void tokenPatternExtractsOnlyWellFormedTokens() throws Exception {
        Pattern token = tokenPattern();
        assertEquals(java.util.Arrays.asList("trend_direction", "top_category"),
                tokensOf(token, "{{trend_direction}}和{{ top_category }}。"));
        assertTrue("empty token must not be extracted",
                tokensOf(token, "趋势{{}}{{   }}。").isEmpty());
        assertTrue("illegal token must not be extracted",
                tokensOf(token, "趋势{{bad-token}}{{a.b}}{{top category}}。").isEmpty());
    }

    private static Pattern tokenPattern() throws Exception {
        Field field = AnalyzeTool.class.getDeclaredField("TOKEN");
        field.setAccessible(true);
        return (Pattern) field.get(null);
    }

    private static List<String> tokensOf(Pattern token, String text) {
        List<String> tokens = new ArrayList<>();
        Matcher matcher = token.matcher(text);
        while (matcher.find()) tokens.add(matcher.group(1));
        return tokens;
    }
}
