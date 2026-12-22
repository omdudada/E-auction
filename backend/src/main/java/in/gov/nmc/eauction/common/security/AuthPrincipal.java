package in.gov.nmc.eauction.common.security;

import java.util.List;
import java.util.Map;

public record AuthPrincipal(
        Long sub,
        String actorType,
        String name,
        Long roleId,
        String roleName,
        Long divisionId,
        Map<String, List<String>> permissions
) {
    public boolean hasPermission(String resource, String action) {
        if (!"STAFF".equals(actorType) || permissions == null) {
            return false;
        }
        List<String> actions = permissions.get(resource);
        return actions != null && actions.contains(action);
    }
}

