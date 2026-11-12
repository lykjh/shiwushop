package com.shiwushop.member.service;

import com.shiwushop.member.model.MemberAccount;
import com.shiwushop.member.vo.MemberGrowthEntryVO;
import com.shiwushop.member.vo.MemberPointEntryVO;
import com.shiwushop.member.vo.MemberPointLotPage;
import com.shiwushop.member.vo.MemberRewardTaskPage;
import com.shiwushop.member.vo.MemberOverview;
import com.shiwushop.member.vo.AdminGrowthEntryPage;
import com.shiwushop.member.vo.AdminPointEntryPage;

import java.time.LocalDateTime;
import java.util.List;

/** 查询和初始化会员账户，提供等级、成长值与积分明细。 */
public interface MemberAccountService {
    /** 列出已启用的公开会员等级。 */
    List<com.shiwushop.member.vo.MemberLevelVO> levels();

    /** 按等级代码加锁读取等级规则。 */
    com.shiwushop.member.vo.MemberLevelVO lockLevel(String code);

    /** 在调用方事务中初始化并锁账户，使余额变动与等级历史串行落账。 */
    MemberAccount initializeAndLock(Long userId);

    /** 读取当前用户的会员概览。 */
    MemberOverview overview(Long userId);

    /** 由管理员读取指定用户的会员概览。 */
    MemberOverview adminOverview(Long actorId, Long userId);

    /** 由管理员按订单和游标查询成长流水。 */
    AdminGrowthEntryPage adminGrowthEntries(Long actorId, Long userId, Long afterId, int size, Long orderId);

    /** 由管理员按订单和游标查询积分流水。 */
    AdminPointEntryPage adminPointEntries(Long actorId, Long userId, Long afterId, int size, Long orderId);

    /** 按游标读取本人的成长流水。 */
    List<MemberGrowthEntryVO> growthEntries(Long userId, Long beforeId, int limit);

    /** 按游标读取本人的积分流水。 */
    List<MemberPointEntryVO> pointEntries(Long userId, Long beforeId, int limit);

    /** 按状态和游标查询本人的积分批次。 */
    MemberPointLotPage pointLots(Long userId, Long afterId, int size, String status);

    /** 按奖励类型、状态和订单查询本人的权益任务。 */
    MemberRewardTaskPage rewardTasks(Long userId, Long afterId, int size, String kind, String status, Long orderId);

    /** 查询用户在指定时间生效的会员等级。 */
    String levelAt(Long userId, LocalDateTime at);
}
