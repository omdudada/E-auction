package in.gov.nmc.eauction.modules.masters;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.nmc.eauction.common.security.RequirePermission;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/masters")
public class MastersController {
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public MastersController(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/divisions")
    public Map<String, Object> listDivisions() {
        List<Map<String, Object>> divisions = jdbc.query(
                """
                SELECT division_id, division_name, division_code
                FROM ea_divisions
                WHERE is_active = TRUE AND deleted_at IS NULL
                ORDER BY division_id
                """,
                (rs, rowNum) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("division_id", String.valueOf(rs.getLong("division_id")));
                    row.put("division_name", rs.getString("division_name"));
                    row.put("division_code", rs.getString("division_code"));
                    return row;
                });
        return Map.of("divisions", divisions);
    }

    @GetMapping("/roles")
    @RequirePermission(resource = "roles", action = "read")
    public Map<String, Object> listRoles() {
        List<Map<String, Object>> roles = jdbc.query(
                """
                SELECT role_id, role_name, permissions_json::text AS permissions_text
                FROM ea_roles
                WHERE is_active = TRUE AND deleted_at IS NULL
                ORDER BY role_id
                """,
                (rs, rowNum) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("role_id", String.valueOf(rs.getLong("role_id")));
                    row.put("role_name", rs.getString("role_name"));
                    try {
                        Map<String, List<String>> perms = objectMapper.readValue(
                                rs.getString("permissions_text"), new TypeReference<>() {});
                        row.put("permissions_json", perms);
                    } catch (Exception ex) {
                        row.put("permissions_json", Map.of());
                    }
                    return row;
                });
        return Map.of("roles", roles);
    }
}

