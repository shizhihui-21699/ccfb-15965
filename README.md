# 多币种钱包：换汇与记账核心

用 Java 17 重写的精确金额、交叉汇率、舍入损益、复式记账、并发余额和套利风控参考实现。核心不依赖 Spring 或数据库，便于直接阅读、测试和移植到 JDBC/服务层。

## 1. 不可破坏的规则

1. **金额只以币种最小单位的整数存储和记账**：`Money(CurrencyInfo, long minorUnits)`。
   - USD/CNY：分，`123` 表示 1.23。
   - JPY/KRW：元，`123` 表示 123 日元。
   - KWD/BHD/OMR：费尔，`1234` 表示 1.234 第纳尔。
2. 不使用 `double` / `float` 计算金额或汇率。汇率输入为十进制字符串/`BigDecimal`，交叉汇率和逆汇率在内部用精确有理数 `Rational` 表示。
3. 用户输入金额若小于币种最小单位，直接拒绝；不会静默丢弃精度。
4. 所有加减和转 `long` 都使用溢出检查。
5. 每张会计凭证按币种保证：

   ```text
   该币种借方发生额合计 = 该币种贷方发生额合计
   ```

6. 用户钱包账户不允许负余额；余额校验和修改在同一把账户锁/同一个数据库事务内完成。
7. 所有写操作支持幂等键，重复请求不会重复记账或重复增加余额。

## 2. 兑换与方向舍入

固定源币金额时：

```text
targetMinor = sourceMinor × rate × 10^(targetDecimals - sourceDecimals)
```

固定目标金额时反向求解。交叉盘经第三币种 `V` 时：

```text
R(from -> to) = R(from -> V) × R(V -> to)
```

逆汇率保存为分数而不是提前做 `1 / rate` 的近似除法。整个交叉汇率、精度换算和源金额先乘成一个精确有理数，**最后只做一次整数舍入**。

默认方向策略：

| 业务方向 | 舍入 | 效果 |
|---|---|---|
| 固定源币，向用户支付目标币 | `FLOOR` | 永不凭空多给最小单位 |
| 固定目标币，向用户收款 | `CEILING` | 永不少收最小单位 |
| 合规/产品要求 `HALF_UP` | 最后一次 `HALF_UP` | 多给的整数单位立即计入舍入损失 |

`ConversionQuote` 同时保留：

- `exactSourceMinor` / `exactTargetMinor`：精确有理数；
- `exactRoundingResidualMinor()`：精确分数舍入差，仅用于审计；
- `roundingAdjustment`：实际可过账的整数最小单位调整；
- `adjustmentType`：舍入收益或舍入损失。

小于一个最小单位的精确残差不能作为可取余额；`RoundingAuditLog` 会逐笔保存精确有理数残差，`src/main/resources/db/schema.sql` 提供了对应的 `rounding_audit` 表。真正发生的整数“多给/多收单位”会立即写入专门的 `pnl:rounding:<CCY>` 损益账户。

### 记账示例

USD 1.00 按 `USD/JPY=150.50` 兑换，若使用 `HALF_UP`，精确值为 150.5 日元，入账 151：

```text
USD:
  Dr wallet:alice:USD              100
  Cr internal:fx-clearing:USD      100

JPY:
  Dr internal:fx-clearing:JPY      150
  Dr pnl:rounding:JPY                1
  Cr wallet:alice:JPY               151
```

USD 和 JPY 各自借贷相等。损益账户是贷方正常余额科目；这里借记 1，表示 1 日元舍入损失。

若使用默认 `FLOOR`，用户得到 150，不产生可被脚本收割的向上舍入单位。

## 3. 高并发余额正确性

`InMemoryLedger` 的做法对应生产数据库中的行锁/乐观锁事务：

1. 幂等键串行化重试；
2. 取出凭证涉及的所有账户并按账户 ID 排序加锁，避免交叉死锁；
3. 汇总同一账户在本凭证中的全部发生额；
4. 先检查所有账户变更后的余额，再统一写入；
5. 保存凭证和幂等结果；
6. `audit()` 重放全部凭证并重建每个账户余额。

测试覆盖：

- 200 个并发请求争抢 100 分：恰好 100 笔成功、100 笔余额不足，余额不为负；
- 32 个并发重试使用同一个幂等键：只生成一张凭证；
- 100 笔并发换汇后余额和借贷恒等仍成立。

生产 JDBC 应保持一个事务提交幂等记录、凭证、分录、余额和舍入审计。可使用 `SELECT ... FOR UPDATE`，或如下条件更新并检查影响行数：

```sql
UPDATE accounts
   SET balance_minor = balance_minor + :delta,
       version = version + 1
 WHERE id = :id
   AND version = :expectedVersion
   AND (:negativeAllowed OR balance_minor + :delta >= 0);
```

## 4. 套利风控为什么不会误伤小额打赏/退款

`RoundingArbitrageGuard` 不使用“金额太小”作为拦截条件。它关注的是脚本套利的组合特征：

- 短窗口内连续、交替的 `A -> B -> A` 闭环；
- 多笔交易累计出现向上舍入调整；
- 异常高的换汇频率；
- 必要时触发 `STEP_UP` 验证，而不是一律拒绝。

只有“多个闭环 + 累计舍入收割单位达到阈值”才会 `BLOCK`；单纯一笔极小换汇、单向转账或高频但没有闭环的行为不会被判定为舍入套利。

`TIP` / `REFUND` 只有在服务端确认存在真实打赏关系、原支付单或退款单等上下文后，才设置 `verifiedBusinessContext=true`；不能信任客户端自行上送该标记。已验证的打赏和退款不计入自换汇闭环。测试模拟了 10,000 笔小额打赏和 10,000 笔退款，均不会被拦截。

## 5. 构建与测试

需要 JDK 17+：

```bash
gradle test
gradle run
```

如果当前 shell 没有全局 `java`，可显式指定 `JAVA_HOME`，例如：

```bash
JAVA_HOME=/path/to/jdk-17-or-21/Contents/Home gradle test
```

测试包含：

- JPY 0 位小数、KWD 3 位小数、USD 2 位小数；
- 拒绝小于最小单位的输入；
- 经 USD 交叉兑换 JPY -> KWD 时“先算总价再舍入”；
- 证明中途舍入美元会错误地多出 1 KWD 最小单位；
- `FLOOR` / `CEILING` / `HALF_UP` 和舍入损益分录；
- 借贷恒等审计；
- 并发扣款、幂等重试和并发换汇；
- 脚本化微小闭环被拦截，而大量合法打赏/退款放行。

## 6. 主要包结构

```text
com.example.wallet.core
├── money      # CurrencyInfo、Currencies、Money
├── util       # Rational 精确有理数
├── fx         # FxRate、FxRateBook、FxQuoteCalculator、舍入方向
├── ledger     # Account、LedgerEntry、Journal、InMemoryLedger
├── wallet     # WalletService、WalletExchangeService、命令和账户号
└── risk       # RoundingArbitrageGuard、RiskDecision、上下文
```

## 7. 上线前还应补齐

- JDBC `Ledger` 实现和数据库唯一约束；
- 汇率源版本、买卖价、点差、报价过期和汇率熔断；
- 分布式滑动窗口风控存储；
- 链上充值/提现对账和最终性处理；
- 按币种的资金头寸、汇兑损益和报表币种折算；
- 多区域部署下的幂等键与账户分片策略。
