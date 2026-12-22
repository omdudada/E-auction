package in.gov.nmc.eauction.common.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class PermissionInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler) {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }

        RequirePermission perm = method.getMethodAnnotation(RequirePermission.class);
        if (perm == null) {
            perm = method.getBeanType().getAnnotation(RequirePermission.class);
        }
        if (perm == null) {
            return true;
        }

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }

        if (!principal.hasPermission(perm.resource(), perm.action())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Missing permission: " + perm.resource() + ":" + perm.action());
        }
        return true;
    }
}

