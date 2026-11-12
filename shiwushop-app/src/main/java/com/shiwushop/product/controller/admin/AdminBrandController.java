package com.shiwushop.product.controller.admin;

import com.shiwushop.common.auth.AdminAuth;
import com.shiwushop.product.dto.brand.BrandSaveDTO;
import com.shiwushop.product.dto.brand.BrandCreateDTO;
import com.shiwushop.product.vo.brand.BrandVO;
import com.shiwushop.product.vo.brand.AdminBrandListVO;

import com.shiwushop.common.Result;
import com.shiwushop.product.service.BrandService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/admin/brands")
@RequiredArgsConstructor
public class AdminBrandController {

    /** 维护商品品牌并提供公开品牌查询。 */
    private final BrandService brandService;
    /** 从当前登录请求核验管理权限。 */
    private final AdminAuth adminAuth;

    /** 管理员创建品牌，并记录创建操作人。 */
    @PostMapping
    public Result<AdminBrandListVO> create(
            @Valid @RequestBody BrandCreateDTO dto, HttpServletRequest request) {
        Long adminId = adminAuth.requireAdmin(request);
        return Result.success(brandService.create(dto, adminId));
    }

    /** 管理员查看品牌管理列表，包括品牌的管理状态。 */
    @GetMapping
    public Result<List<AdminBrandListVO>> list(HttpServletRequest request) {
        adminAuth.requireAdmin(request);
        return Result.success(brandService.adminList());
    }

    /** 管理员修改指定品牌的资料，服务层处理归属和字段校验。 */
    @PutMapping("/{id}")
    public Result<BrandVO> update(
            @PathVariable Long id,
            @Valid @RequestBody BrandSaveDTO dto,
            HttpServletRequest request) {
        Long adminId = adminAuth.requireAdmin(request);
        return Result.success(brandService.update(id, dto, adminId));
    }
}
