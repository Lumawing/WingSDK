# 插屏广告

[返回接入指南](../QUICK_START.md)

用于关卡结束、页面切换等合适的业务间隙。先初始化 Wing；以下方法放进现有 Activity，文件顶部添加 `import com.lumawing.sdk.WingSDK;` 和 `import com.lumawing.sdk.api.*;`。

## 1 展示广告

在业务触发点、当前 Activity 处于前台时，在主线程调用 `showInterstitial()`：

```java
private void showInterstitial() {
    WingSDK.interstitial().show(this, new WingAdListener() {
        @Override public void onClosed() {
            // 广告关闭，继续关卡或页面流程
        }
        @Override public void onError(WingError error) {
            // 暂无广告或展示失败，继续关卡或页面流程
        }
    });
}
```

## 2 接入说明

Wing 自动预加载和补充缓存；无需手动 `load()`，也无需保存广告对象或调用 `close()`。未就绪时通过 `onError()` 返回，不会之后自动补弹。

回调在主线程执行；后台未配置插屏广告时，`onError()` 返回 `WING-3001`，继续业务即可。

插屏不发放激励奖励，标准收益事件由 Wing 自动处理。多个广告位或需要加载通知时，见[进阶用法](ADVANCED_ADS.md)。
