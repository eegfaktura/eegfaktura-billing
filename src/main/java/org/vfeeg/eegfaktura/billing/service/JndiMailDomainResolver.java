package org.vfeeg.eegfaktura.billing.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.naming.Context;
import javax.naming.NameNotFoundException;
import javax.naming.NamingEnumeration;
import javax.naming.NamingException;
import javax.naming.directory.Attribute;
import javax.naming.directory.DirContext;
import javax.naming.directory.InitialDirContext;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;

/**
 * {@link MailDomainResolver} with the JDK's JNDI DNS provider (module jdk.naming.dns, part of the runtime image): no
 * dependency. The name servers are those of the system resolver; 2 s per try, one retry.
 */
@Component
@Slf4j
public class JndiMailDomainResolver implements MailDomainResolver {

    @Override
    public Answer lookup(String domain) {
        Hashtable<String, String> env = new Hashtable<>();
        env.put(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.dns.DnsContextFactory");
        env.put("com.sun.jndi.dns.timeout.initial", "2000");
        env.put("com.sun.jndi.dns.timeout.retries", "1");
        DirContext context = null;
        try {
            context = new InitialDirContext(env);
            List<String> mx = records(context, domain, "MX");
            if (mx.stream().anyMatch(record -> !isNullMx(record))) {
                return Answer.MX;
            }
            if (!mx.isEmpty()) {
                return Answer.NO_MAIL; // only "0 ." : the domain says it takes no mail
            }
            if (!records(context, domain, "A").isEmpty() || !records(context, domain, "AAAA").isEmpty()) {
                return Answer.ADDRESS_ONLY;
            }
            return Answer.NO_MAIL;
        } catch (NameNotFoundException e) {
            return Answer.NO_MAIL; // NXDOMAIN
        } catch (NamingException | RuntimeException e) {
            log.debug("Mail domain lookup without answer: {}", e.getClass().getSimpleName());
            return Answer.UNKNOWN;
        } finally {
            if (context != null) {
                try {
                    context.close();
                } catch (NamingException ignored) {
                    // nothing left to release
                }
            }
        }
    }

    private static List<String> records(DirContext context, String domain, String type) throws NamingException {
        Attribute attribute = context.getAttributes(domain, new String[]{type}).get(type);
        List<String> records = new ArrayList<>();
        if (attribute != null) {
            NamingEnumeration<?> all = attribute.getAll();
            while (all.hasMore()) {
                records.add(String.valueOf(all.next()));
            }
        }
        return records;
    }

    /** "0 ." : preference and the root as target (RFC 7505). */
    static boolean isNullMx(String mxRecord) {
        String[] parts = mxRecord.trim().split("\\s+");
        return parts.length == 2 && ".".equals(parts[1]);
    }
}
