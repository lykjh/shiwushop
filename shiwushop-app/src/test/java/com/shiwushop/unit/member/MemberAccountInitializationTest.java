package com.shiwushop.unit.member;

import com.shiwushop.common.BusinessException;
import com.shiwushop.common.auth.AccountSecurity;
import com.shiwushop.member.MemberSettings;
import com.shiwushop.member.mapper.MemberMapper;
import com.shiwushop.member.model.MemberAccount;
import com.shiwushop.member.service.impl.MemberAccountServiceImpl;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MemberAccountInitializationTest {
    private final MemberMapper mapper = mock(MemberMapper.class);
    private final MemberSettings settings = new MemberSettings(true, "2026-11-01T00:00:00");
    private final MemberAccountServiceImpl service = new MemberAccountServiceImpl(
            mapper, settings, mock(AccountSecurity.class), Clock.systemUTC());

    private MemberAccount account() {
        var account = new MemberAccount();
        account.setUserId(7L);
        account.setJoinedAt(LocalDateTime.parse("2026-11-02T12:00:00"));
        when(mapper.lockAccount(7L)).thenReturn(account);
        return account;
    }

    @Test
    void existingMemberStillLocksBalanceWithoutRewritingInitialization() {
        var account = account();
        when(mapper.account(7L)).thenReturn(account);
        when(mapper.hasInitialHistory(7L)).thenReturn(true);

        assertSame(account, service.initializeAndLock(7L));

        verify(mapper).lockAccount(7L);
        verify(mapper, never()).initialize(any(), any());
        verify(mapper, never()).initializeHistory(any());
    }

    @Test
    void missingMemberInitializesBeforeLockingAndUsesPersistedJoinTime() {
        var account = account();

        assertSame(account, service.initializeAndLock(7L));

        var order = inOrder(mapper);
        order.verify(mapper).initialize(7L, settings.rewardStartAt());
        order.verify(mapper).lockAccount(7L);
        order.verify(mapper).initializeHistory(account);
    }

    @Test
    void legacyAccountWithoutInitialHistoryIsRepaired() {
        var account = account();
        when(mapper.account(7L)).thenReturn(account);

        service.initializeAndLock(7L);

        verify(mapper, never()).initialize(any(), any());
        verify(mapper).initializeHistory(account);
    }

    @Test
    void nonexistentUserCannotCreateHistory() {
        var error = assertThrows(BusinessException.class, () -> service.initializeAndLock(7L));
        assertEquals("会员用户不存在", error.getMessage());
        verify(mapper, never()).hasInitialHistory(any());
        verify(mapper, never()).initializeHistory(any());
    }
}
