package ca.sillage.browser;
import static ca.sillage.browser.NavigationPolicy.Decision.*;
public class PolicyTest {
    static int passed;
    static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        passed++;
    }
    public static void main(String[] args) {
        String[] blocked = {"https://reddit.com", "https://www.reddit.com/r/test",
            "https://old.REDDIT.com./", "https://redd.it/123", "https://i.redd.it/a.jpg",
            "https://m.facebook.com/", "https://fb.watch/a", "http://facebook.com",
            "https://static.xx.fbcdn.net/x", "https://www.redditmedia.com/",
            "https://facebook.net/", "https://www.messenger.com/", "https://reddit.app.link/a"};
        for (String url : blocked) check(NavigationPolicy.decide(url)==BLOCKED, url);
        for (String url : new String[]{"https://example.org/reddit.com", "https://notfacebook.com",
                "https://reddit.com.example.org/", "https://example.org?q=facebook.com"})
            check(NavigationPolicy.decide(url)==ALLOW, url);
        for (String url : new String[]{"javascript:alert(1)", "file:///sdcard/foo", "intent://facebook.com",
                "http://example.org", "https://reddit.com@safe.example", "https://safe.example@reddit.com",
                "https://r%65ddit.com", "https://reddit.com\\@safe.example", "data:text/plain,hello"})
            check(NavigationPolicy.decide(url)!=ALLOW, url);
        check(NavigationPolicy.decide(NavigationPolicy.fromInput("Reddit.com/r/example"))==BLOCKED, "bare domain");
        check(NavigationPolicy.fromInput("café Val d'Or").startsWith("https://www.google.com/search?q="), "search");
        check(NavigationPolicy.fromInput("example.com").equals("https://example.com"), "bare address");
        long m=FocusPolicy.MINUTE;
        check(FocusPolicy.permittedDuration(10*m,30*m,27*m)==3*m, "clamped session");
        check(FocusPolicy.addUsage(29*m,3*m,30*m)==30*m, "capped budget");
        check(!FocusPolicy.canStart(100,101,30*m,0), "cooldown");
        check(!FocusPolicy.canStart(100,99,30*m,30*m), "daily limit");
        check(FocusPolicy.canStart(100,100,30*m,29*m), "start");
        check(FocusPolicy.reserveBreak(100,5*m)==100+7*m, "process-death reservation");
        check(FocusPolicy.finishBreak(100)==100+2*m, "normal break");
        check(FocusPolicy.clock(61_000).equals("1:01"), "clock");
        System.out.println("OK — " + passed + " policy assertions");
    }
}
