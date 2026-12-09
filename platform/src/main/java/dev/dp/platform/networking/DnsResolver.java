package dev.dp.platform.networking;

import org.springframework.stereotype.Component;

import javax.naming.NamingEnumeration;
import javax.naming.directory.Attribute;
import javax.naming.directory.Attributes;
import javax.naming.directory.InitialDirContext;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;

/**
 * Small DNS lookup wrapper. Keeping this behind a component makes the domain
 * verification logic testable and gives every lookup the same short timeout.
 */
@Component
public class DnsResolver {

    public List<String> lookup(String name, String type) {
        Hashtable<String, String> env = new Hashtable<>();
        env.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");
        env.put("com.sun.jndi.dns.timeout.initial", "3000");
        env.put("com.sun.jndi.dns.timeout.retries", "1");
        InitialDirContext ctx = null;
        try {
            ctx = new InitialDirContext(env);
            Attributes attrs = ctx.getAttributes(name, new String[]{type});
            Attribute attr = attrs.get(type);
            if (attr == null) return List.of();
            List<String> values = new ArrayList<>();
            NamingEnumeration<?> all = attr.getAll();
            while (all.hasMore()) values.add(String.valueOf(all.next()));
            return values;
        } catch (Exception e) {
            return List.of();
        } finally {
            if (ctx != null) {
                try {
                    ctx.close();
                } catch (Exception ignored) {
                    // best effort
                }
            }
        }
    }
}
