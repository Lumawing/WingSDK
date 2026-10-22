# 激励广告

[返回接入指南](../QUICK_START.md)

用于用户主动观看广告领取奖励。先初始化 Wing；以下方法放进现有 Activity，文件顶部添加 `import com.lumawing.sdk.WingSDK;` 和 `import com.lumawing.sdk.api.*;`。

## 1 展示广告

用户点击“看广告领奖”时，在当前前台 Activity 的主线程调用 `showRewarded()`：

```java
private void showRewarded() {
    WingSDK.rewarded().show(this, new WingAdListener() {
        @Override public void onReward() {
            // 调用业务层发放奖励，只在这里发奖
        }
        @Override public void onClosed() {
            // 广告关闭，恢复业务
        }
        @Override public void onError(WingError error) {
            // 暂无广告或展示失败，结束等待并提示用户
            // 联调时通过 error.getCode() 查看错误码
        }
    });
}
```

## 2 接入说明

- **自动加载：** TopOn 就绪且应用进入前台后，Wing 自动预加载并补充缓存。无需手动 `load()`，也无需保存广告对象或调用 `close()`。
- **回调：** 回调在主线程执行；后台未配置激励广告时，`onError()` 返回 `WING-3001`，继续业务即可。
- **暂无广告：** `show()` 会自行检查，未就绪走 `onError()`；本次结束，不会加载完成后突然补弹。
- **奖励：** 只在 `onReward()` 发放。奖励可能晚于关闭回调，交给业务层处理，不依赖广告页面仍存在。
- **收益：** 标准收益事件由 Wing 自动处理，CP 不重复上报。

默认同类型只有一个后台广告位；多个广告位或需要加载通知时，见[进阶用法](ADVANCED_ADS.md)。
