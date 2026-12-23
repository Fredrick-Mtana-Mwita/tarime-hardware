package africa.finishers.identity.api;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The visitor's address for login limits. Behind a host's proxies the connection itself comes from the proxy,
 * so the address is taken from X-Forwarded-For, counting from the right: every trusted proxy appends one entry,
 * while anything further left can be invented by the visitor. With no trusted proxies the header is ignored.
 */
@Component
public class ClientAddress {
    private static final Logger LOG=LoggerFactory.getLogger(ClientAddress.class);
    private final int trustedProxies;
    private final boolean logChain;
    public ClientAddress(@Value("${fpa.proxy.trusted-count:0}") int trustedProxies,@Value("${fpa.proxy.log-chain:false}") boolean logChain){
        if(trustedProxies<0||trustedProxies>10)throw new IllegalArgumentException("fpa.proxy.trusted-count must be between 0 and 10");
        this.trustedProxies=trustedProxies;this.logChain=logChain;
    }
    public String of(HttpServletRequest request){
        List<String> chain=new ArrayList<>();
        for(String header:Collections.list(request.getHeaders("X-Forwarded-For")))
            for(String entry:header.split(","))if(!entry.isBlank())chain.add(entry.strip());
        if(logChain)LOG.info("Proxy chain, left to right, partly hidden: {}",chain.stream().limit(12).map(ClientAddress::masked).toList());
        if(trustedProxies==0||chain.size()<trustedProxies)return request.getRemoteAddr();
        return chain.get(chain.size()-trustedProxies);
    }
    /** Keeps only the start of an address, and only characters an address can contain. */
    private static String masked(String entry){
        String safe=entry.replaceAll("[^0-9A-Fa-f.:]","");
        return safe.substring(0,Math.min(safe.length(),6))+"*";
    }
}
