package in.gov.nmc.eauction.modules.shops;

import in.gov.nmc.eauction.common.audit.AuditService;
import in.gov.nmc.eauction.common.security.AuthPrincipal;
import in.gov.nmc.eauction.modules.shops.ShopDtos.CreateShopRequest;
import in.gov.nmc.eauction.modules.shops.ShopDtos.UpdateShopRequest;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ShopService {
    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public ShopService(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    public List<Map<String, Object>> listShops(Long divisionId, String status) {
        StringBuilder sql = new StringBuilder(
                """
                SELECT s.shop_id, s.shop_no, s.complex_name, s.division_id,
                       d.division_name, d.division_code, s.floor_no,
                       s.carpet_area_sqft, s.reserved_category, s.base_reserve_price,
                       s.monthly_rent, s.latitude, s.longitude, s.shop_status, s.created_at
                FROM ea_shops s
                JOIN ea_divisions d ON d.division_id = s.division_id
                WHERE s.deleted_at IS NULL
                """);
        List<Object> params = new ArrayList<>();
        if (divisionId != null) {
            sql.append(" AND s.division_id = ?");
            params.add(divisionId);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND s.shop_status = ?");
            params.add(status.trim().toUpperCase());
        }
        sql.append(" ORDER BY s.shop_id DESC");

        return jdbc.query(sql.toString(), (rs, rowNum) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("shopId", rs.getLong("shop_id"));
            row.put("shopNo", rs.getString("shop_no"));
            row.put("complexName", rs.getString("complex_name"));
            row.put("divisionId", rs.getLong("division_id"));
            row.put("divisionName", rs.getString("division_name"));
            row.put("divisionCode", rs.getString("division_code"));
            row.put("floorNo", rs.getString("floor_no"));
            row.put("carpetAreaSqft", rs.getBigDecimal("carpet_area_sqft"));
            row.put("reservedCategory", rs.getString("reserved_category"));
            row.put("baseReservePrice", rs.getBigDecimal("base_reserve_price"));
            row.put("monthlyRent", rs.getBigDecimal("monthly_rent"));
            row.put("latitude", rs.getBigDecimal("latitude"));
            row.put("longitude", rs.getBigDecimal("longitude"));
            row.put("shopStatus", rs.getString("shop_status"));
            row.put("createdAt", rs.getTimestamp("created_at").toInstant().toString());
            return row;
        }, params.toArray());
    }

    @Transactional
    public Map<String, Object> createShop(CreateShopRequest dto, AuthPrincipal actor, String ipAddress) {
        Integer divCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ea_divisions WHERE division_id = ? AND is_active = TRUE AND deleted_at IS NULL",
                Integer.class,
                dto.divisionId());
        if (divCount == null || divCount == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or inactive divisionId");
        }

        String category = (dto.reservedCategory() != null && !dto.reservedCategory().isBlank())
                ? dto.reservedCategory()
                : "OPEN";
        BigDecimal monthlyRent = dto.monthlyRent() != null ? dto.monthlyRent() : BigDecimal.ZERO;

        Long shopId;
        try {
            shopId = jdbc.queryForObject(
                    """
                    INSERT INTO ea_shops (
                        shop_no, complex_name, division_id, floor_no, carpet_area_sqft,
                        reserved_category, base_reserve_price, monthly_rent,
                        latitude, longitude, shop_status, created_by
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'AVAILABLE', ?)
                    RETURNING shop_id
                    """,
                    Long.class,
                    dto.shopNo().trim(),
                    dto.complexName().trim(),
                    dto.divisionId(),
                    dto.floorNo() != null ? dto.floorNo().trim() : null,
                    dto.carpetAreaSqft(),
                    category,
                    dto.baseReservePrice(),
                    monthlyRent,
                    dto.latitude(),
                    dto.longitude(),
                    actor.sub());
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Shop already exists in this complex and division");
        }

        Map<String, Object> auditData = new LinkedHashMap<>();
        auditData.put("shopNo", dto.shopNo().trim());
        auditData.put("complexName", dto.complexName().trim());
        auditData.put("divisionId", dto.divisionId());
        auditData.put("baseReservePrice", dto.baseReservePrice());
        auditData.put("reservedCategory", category);
        audit.log("STAFF", actor.sub(), "SHOP_CREATED", "ea_shops", shopId, null, auditData, ipAddress);

        return Map.of("shopId", shopId, "shopStatus", "AVAILABLE");
    }

    @Transactional
    public Map<String, Object> updateShop(Long shopId, UpdateShopRequest dto, AuthPrincipal actor, String ipAddress) {
        List<Map<String, Object>> existing = jdbc.queryForList(
                "SELECT shop_id, shop_no, complex_name, floor_no, carpet_area_sqft, reserved_category, base_reserve_price, monthly_rent, shop_status FROM ea_shops WHERE shop_id = ? AND deleted_at IS NULL",
                shopId);
        if (existing.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Shop not found");
        }

        Map<String, Object> oldRow = existing.get(0);
        if ("IN_AUCTION".equals(oldRow.get("shop_status")) || "ALLOTTED".equals(oldRow.get("shop_status"))) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot modify a shop that is currently IN_AUCTION or ALLOTTED");
        }

        jdbc.update(
                """
                UPDATE ea_shops
                SET shop_no = COALESCE(?, shop_no),
                    complex_name = COALESCE(?, complex_name),
                    floor_no = COALESCE(?, floor_no),
                    carpet_area_sqft = COALESCE(?, carpet_area_sqft),
                    reserved_category = COALESCE(?, reserved_category),
                    base_reserve_price = COALESCE(?, base_reserve_price),
                    monthly_rent = COALESCE(?, monthly_rent),
                    latitude = COALESCE(?, latitude),
                    longitude = COALESCE(?, longitude),
                    shop_status = COALESCE(?, shop_status),
                    updated_by = ?,
                    updated_at = CURRENT_TIMESTAMP
                WHERE shop_id = ?
                """,
                dto.shopNo() != null ? dto.shopNo().trim() : null,
                dto.complexName() != null ? dto.complexName().trim() : null,
                dto.floorNo() != null ? dto.floorNo().trim() : null,
                dto.carpetAreaSqft(),
                dto.reservedCategory(),
                dto.baseReservePrice(),
                dto.monthlyRent(),
                dto.latitude(),
                dto.longitude(),
                dto.shopStatus(),
                actor.sub(),
                shopId);

        Map<String, Object> newVals = new LinkedHashMap<>();
        if (dto.baseReservePrice() != null) newVals.put("baseReservePrice", dto.baseReservePrice());
        if (dto.shopStatus() != null) newVals.put("shopStatus", dto.shopStatus());
        audit.log(
                "STAFF",
                actor.sub(),
                "SHOP_UPDATED",
                "ea_shops",
                shopId,
                Map.of("shopStatus", oldRow.get("shop_status")),
                newVals,
                ipAddress);

        return Map.of("shopId", shopId, "updated", true);
    }
}

