# 归因接口

[返回接入指南](../QUICK_START.md)

Wing 封装 AF 的安装归因。CP 使用 Wing 返回的数据，不需要直接调用 AF。

**归因是异步的，首次安装可能等待较长时间，返回时间不固定。不要等待归因结果才进入应用，也不要用归因回调关闭启动页或解除全局加载状态。**

推荐接入顺序：

1. Application 中调用 Wing 初始化，正常进入首页或游戏。
2. 在需要展示归因的页面注册监听。尚未返回时显示“归因获取中”，业务按不依赖归因的默认流程运行。
3. 收到有效结果后，再刷新归因文本或依赖归因的业务状态；不要重新进入应用、重启页面或重复执行一次性业务。

`UNKNOWN`、超时或请求失败都不代表自然量。没有结果时继续业务；失败后保留已有有效结果，不循环调用初始化或查询来等待归因。

```java
import com.lumawing.sdk.WingSDK;
import com.lumawing.sdk.api.*;
```

## 1 查询当前结果

放在需要读取归因的业务方法中。此接口只读取当前结果，不发起归因请求，不要轮询等待：

```java
WingAttributionResult result = WingSDK.getAttribution();
WingAttributionStatus status = result.getStatus();
String mediaSource = result.getMediaSource();
String campaign = result.getCampaign();
```

| 状态 | 含义 |
| --- | --- |
| `UNKNOWN` | 尚无有效结论，不能当成自然量 |
| `ORGANIC` | 自然量 |
| `NON_ORGANIC` | 非自然量 |

`mediaSource` 为媒体来源，`campaign` 为广告活动，未提供时可能为 `null`。

## 2 监听结果变化

推荐使用监听。在已经进入的首页或游戏 Activity 中添加以下成员和方法，并在 `onCreate()` 中调用 `observeAttribution()`；进入页面的逻辑放在正常启动流程中，不放在回调里：

```java
private WingSubscription attributionSubscription;

private void observeAttribution() {
    if (attributionSubscription != null) attributionSubscription.close();
    attributionSubscription = WingSDK.addAttributionListener(
        new WingAttributionListener() {
            @Override public void onChanged(WingAttributionResult result) {
                if (result.getStatus() == WingAttributionStatus.UNKNOWN) {
                    // 可显示“归因获取中”；应用已正常进入，不阻塞操作
                    return;
                }
                // 在当前页面刷新归因展示或相关业务状态
                // 使用 result.getStatus() / getMediaSource() / getCampaign()
                // 不在这里跳转首页、重新加载游戏或重复发奖
            }
            @Override public void onError(WingError error) {
                // 继续业务并保留已有有效结果；不要把失败当成自然量
            }
        }
    );
}
```

注册后会先通知当前状态，再通知后续有效变化；即使结果早于页面注册返回，也能读到当前结果。回调在主线程执行，刷新应轻量，避免阻塞界面。允许在初始化前注册；归因回调不会阻塞 SDK 初始化，SDK 初始化完成也不代表归因已返回。

## 3 取消监听

添加以下方法，并在 Activity 的 `onDestroy()` 中调用 `releaseAttribution()`：

```java
private void releaseAttribution() {
    if (attributionSubscription != null) attributionSubscription.close();
    attributionSubscription = null;
}
```

当前提供安装归因查询与监听，暂不包含深链路接口。
