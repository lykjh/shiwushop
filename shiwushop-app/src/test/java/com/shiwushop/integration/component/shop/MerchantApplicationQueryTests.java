package com.shiwushop.integration.component.shop;

import com.shiwushop.merchant.dto.application.MerchantApplicationDecisionDTO;
import com.shiwushop.merchant.dto.application.MerchantApplicationSaveDTO;
import com.shiwushop.merchant.dto.application.MerchantApplicationSaveDTO.Document;
import com.shiwushop.merchant.service.MerchantApplicationService;
import com.shiwushop.merchant.vo.application.MerchantApplicationVO;
import com.shiwushop.support.TestAccounts;
import org.apache.ibatis.session.SqlSession;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class MerchantApplicationQueryTests {
    @Autowired JdbcTemplate jdbc;
    @Autowired SqlSession sql;
    @Autowired MerchantApplicationService applications;

    @Test
    void pendingLoadsOnlyTheCurrentVersionOfTheFirstHundredApplications() {
        long owner = new TestAccounts(jdbc).create("USER", "Shop123!").id();
        long previous = credential(owner);
        long current = credential(owner);
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 101; i++) {
            int version = i % 2 + 1;
            jdbc.update("""
                    INSERT INTO merchant_applications(applicant_user_id,shop_name,business_type,status,version)
                    VALUES (?,UUID(),'PERSONAL','SUBMITTED',?)
                    """, owner, version);
            long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            ids.add(id);
            if (version == 2) insertDocument(id, 1, "IDENTITY", previous);
            insertDocument(id, version, "IDENTITY", current);
            insertDocument(id, version, "BUSINESS_LICENSE", previous);
        }
        sql.clearCache();
        int before = selects();
        var page = applications.pending();
        int queries = selects() - before;
        System.out.println("100 pending applications SELECTs=" + queries);
        assertEquals(ids.subList(0, 100), page.stream().map(MerchantApplicationVO::id).toList());
        for (var row : page) {
            assertEquals(List.of(new MerchantApplicationVO.Document("IDENTITY", current, null),
                    new MerchantApplicationVO.Document("BUSINESS_LICENSE", previous, null)), row.documents());
        }
        assertEquals(2, queries);
    }

    @Test
    void resubmissionKeepsTheRejectedVersionInHistoryOnlyAndApprovesTheEarliestExpiry() {
        var accounts = new TestAccounts(jdbc);
        long owner = accounts.create("USER", "Shop123!").id();
        long reviewer = accounts.create("ADMIN", "Shop123!").id();
        long oldMedia = credential(owner);
        long identity = credential(owner);
        long license = credential(owner);
        String name = "麦田-" + UUID.randomUUID();
        var draft = applications.create(owner, new MerchantApplicationSaveDTO(name, "PERSONAL",
                List.of(new Document("IDENTITY", oldMedia, null))));
        long id = draft.id();
        applications.submit(owner, id);
        applications.decide(reviewer, id, new MerchantApplicationDecisionDTO(1L, false, "照片模糊"));
        LocalDate date = LocalDate.of(2099, 6, 1);
        applications.update(owner, id, new MerchantApplicationSaveDTO(name, "REGISTERED",
                List.of(new Document("IDENTITY", identity, date.plusYears(1)),
                        new Document("BUSINESS_LICENSE", license, date))));
        assertNull(applications.mine(owner, id).rejectReason());
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM merchant_applications WHERE id=? AND submitted_at IS NULL
                AND reviewed_at IS NULL AND reviewed_by_user_id IS NULL AND reject_reason IS NULL
                """, Integer.class, id));
        var submitted = applications.submit(owner, id);
        assertEquals(2L, submitted.version());
        assertEquals(submitted, applications.submit(owner, id));
        assertNull(submitted.rejectReason());
        var accept = new MerchantApplicationDecisionDTO(2L, true, null);
        var approved = applications.decide(reviewer, id, accept);
        assertEquals(approved, applications.decide(reviewer, id, accept));
        assertEquals(approved, applications.mine(owner, id));
        assertEquals(submitted.documents(), approved.documents());
        assertEquals("照片模糊", jdbc.queryForObject("""
                SELECT reason FROM merchant_application_reviews WHERE application_id=? AND application_version=1
                """, String.class, id));
        assertEquals(oldMedia, jdbc.queryForObject("""
                SELECT media_id FROM merchant_application_documents WHERE application_id=? AND application_version=1
                """, Long.class, id));
        assertEquals(date, jdbc.queryForObject("""
                SELECT qualification_valid_until FROM shops WHERE id=? AND qualification_revoked=0 AND enabled=0
                """, LocalDate.class, approved.shopId()));
        applications.withdraw(owner, id);
        applications.update(owner, id, new MerchantApplicationSaveDTO(name, "PERSONAL",
                List.of(new Document("IDENTITY", identity, null))));
        applications.submit(owner, id);
        var renewed = applications.decide(reviewer, id, new MerchantApplicationDecisionDTO(3L, true, null));
        assertEquals(approved.shopId(), renewed.shopId());
        assertNull(jdbc.queryForObject("""
                SELECT qualification_valid_until FROM shops WHERE id=? AND qualification_revoked=0 AND enabled=0
                """, LocalDate.class, approved.shopId()));
    }

    private int selects() {
        return jdbc.queryForObject("SHOW SESSION STATUS LIKE 'Com_select'", (r, n) -> r.getInt(2));
    }

    private long credential(long owner) {
        jdbc.update("""
                INSERT INTO media_assets(uploaded_by_user_id,storage_key,mime_type,byte_size,width,height,sha256,status,purpose)
                VALUES (?,UUID(),'image/png',8,1,1,UNHEX(SHA2(UUID(),256)),'READY','CREDENTIAL')
                """, owner);
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private void insertDocument(long id, int version, String type, long media) {
        jdbc.update("""
                INSERT INTO merchant_application_documents(application_id,application_version,document_type,media_id)
                VALUES (?,?,?,?)
                """, id, version, type, media);
    }
}
