# 广告进阶用法

[返回接入指南](../QUICK_START.md)

普通激励、插屏接入只需调用 `show()`。以下能力按需使用，不是必接步骤。

## 1 查询是否就绪

在 Activity 的主线程业务方法中调用：

```java
boolean ready = WingSDK.rewarded().getAvailability().getReady();
```

可用于刷新按钮状态；不必定时轮询。即使这里返回 `true`，展示时仍以 `show()` 的回调为准。

## 2 获取加载通知

需要明确获知某次加载等待结果时，可以保存一个广告对象：

```java
private WingAd rewarded;

private void waitForRewarded() {
    if (rewarded == null) rewarded = WingSDK.rewarded();
    rewarded.load(this, new WingAdListener() {
        @Override public void onLoaded() {
            // 更新“看广告”按钮；不要在这里自动弹出激励广告
        }
        @Override public void onError(WingError error) {
            // 结束等待；页面已销毁时不要更新页面
        }
    });
}
```

`load()` 等待或复用同一个广告位缓存，不会重复创建缓存。该次等待结束后监听也随之结束；它不是持续的缓存状态订阅。无需自行循环加载或失败后立即重试。

## 3 主动取消

业务决定提前结束等待、但 Activity 还未销毁时，可调用：

```java
private void cancelRewardedWait() {
    if (rewarded != null) {
        rewarded.close();
        rewarded = null;
    }
}
```

`close()` 会结束此对象的等待并返回 `WING-3013`；对象关闭后不能继续使用。它不清空共享缓存，也不强制关闭正在播放的广告。取消时的错误回调可能立即触发，应先更新业务自己的取消状态。

Activity 销毁时，Wing 自动取消该页面的加载等待。已经开始播放的广告仍按实际播放结果处理回调，奖励应交给业务层处理；不要依赖已销毁的页面。

## 4 多个广告位

同类型只有一个广告位时使用无参数接口。如果后台配置了同类型多个位，Wing 不会随意选择，返回 `WING-3004`。

调用 `WingSDK.getPlacements(WingAdType.REWARDED)` 获取当前配置，从中选择业务对应的 `WingAdPlacement`，再用 `WingSDK.rewarded(selectedPlacement).show(activity, listener)` 展示。业务与广告位的对应关系由 Wing 维护方提供；插屏和开屏同理。

## 5 完整方法

| 方法 | 说明 |
| --- | --- |
| `show(activity, listener)` | 尝试展示，未就绪通过回调报错 |
| `load(activity, listener)` | 加载或等待可用广告，仅需要加载通知时使用 |
| `getAvailability()` | 返回配置状态、就绪状态及错误原因 |
| `show(activity, container, listener)` | 开屏使用自定义 ViewGroup 容器，通常使用默认全屏即可 |
| `close()` | 主动取消该对象等待并停止使用它 |

更多错误见[错误码表](../DEBUG_AND_ERROR_CODES.md)。

需要展示或点击通知时，按需实现 `onShown()`、`onClicked()`。回调在主线程执行；`onLoaded()` 仅用于显式 `load()` 的加载通知，直接调用 `show()` 不会触发它。

横幅、原生仅保留框架，返回 `WING-3014`；视频流尚未提供接口。
