package dev.omatheusmesmo.ahem.application.oauth;

import java.util.EnumMap;
import java.util.Map;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;

import dev.omatheusmesmo.ahem.application.port.OAuthProviderPort;
import dev.omatheusmesmo.ahem.domain.Network;

@ApplicationScoped
public class OAuthProviderIndex {

    private final Map<Network, OAuthProviderPort> byNetwork;

    OAuthProviderIndex(Instance<OAuthProviderPort> providers) {
        Map<Network, OAuthProviderPort> resolved = new EnumMap<>(Network.class);
        Map<Network, Integer> priority = new EnumMap<>(Network.class);
        for (Instance.Handle<OAuthProviderPort> handle : providers.handles()) {
            OAuthProviderPort provider = handle.get();
            Network network = provider.network();
            int beanPriority = priorityOf(handle.getBean().getBeanClass());
            Integer existing = priority.get(network);
            if (existing == null || beanPriority > existing) {
                resolved.put(network, provider);
                priority.put(network, beanPriority);
            }
        }
        this.byNetwork = Map.copyOf(resolved);
    }

    public OAuthProviderPort require(Network network) {
        OAuthProviderPort provider = byNetwork.get(network);
        if (provider == null) {
            throw new NetworkNotConfiguredException(network, "No OAuth adapter is registered for " + network);
        }
        return provider;
    }

    public Map<Network, OAuthProviderPort> all() {
        return byNetwork;
    }

    private static int priorityOf(Class<?> type) {
        Class<?> current = type;
        while (current != null && current != Object.class) {
            Priority annotation = current.getAnnotation(Priority.class);
            if (annotation != null) {
                return annotation.value();
            }
            current = current.getSuperclass();
        }
        return 0;
    }
}
