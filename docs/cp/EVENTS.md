# 事件上报

[返回接入指南](../QUICK_START.md)

```java
import com.lumawing.sdk.WingSDK;
import com.lumawing.sdk.api.*;
import java.util.HashMap;
import java.util.Map;
```

## 1 标准广告收益事件

由 Wing 根据激励、插屏的收益回调自动处理，**CP 不需要调用事件接口**：

| 事件 | 处理方式 |
| --- | --- |
| `ad_impression` | Firebase 上报原始单次收益；AF 按后台拦截、扣量规则处理后上报 |
| `ad_impression_001` | Firebase 和 AF 共用拦截、扣量后的净美元累计，达到 0.01 美元时成对生成 |

开屏不进入这两个标准事件。成对生成不代表两个平台同时到账。

## 2 非标准事件接口

| 方法 | 参数 | 返回 |
| --- | --- | --- |
| `WingSDK.trackEvent(name)` | 事件名 | `WingEventSubmitResult` |
| `WingSDK.trackEvent(name, parameters)` | 事件名、参数 Map | `WingEventSubmitResult` |

调用示例（放在业务方法中）：

```java
Map<String, Object> parameters = new HashMap<>();
parameters.put("round", 1);
WingEventSubmitResult result = WingSDK.trackEvent("w_round", parameters);
boolean accepted = result.getAccepted();
String errorCode = result.getError().getCode();
```

**当前版本仅保留接口，尚未实现非标准事件上报。** 上述调用固定返回 `accepted=false`、`WING-6001`，不会发送或缓存事件；不要把它当作上报成功，也不要持续重试。
