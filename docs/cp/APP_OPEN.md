# 开屏广告

[返回接入指南](../QUICK_START.md)

开屏由启动页控制：**加载成功后展示，关闭或失败后进入业务**。以下代码合并到现有启动 Activity，文件顶部添加 `import com.lumawing.sdk.WingSDK;` 和 `import com.lumawing.sdk.api.*;`。

## 1 加载与展示

先完成 Wing 初始化。以下方法均在主线程执行，启动页首次获得窗口焦点时请求一次广告，使用 SDK 默认全屏容器：

```java
private WingAd splash;
private boolean splashStarted;
private boolean startupFinished;

private final WingAdListener splashListener = new WingAdListener() {
    @Override public void onLoaded() {
        if (startupFinished || isFinishing() || isDestroyed()) return;
        if (hasWindowFocus()) {
            splash.show(ActivityName.this, this);
        } else {
            finishStartup(); // 已离开前台，跳过本次开屏
        }
    }
    @Override public void onClosed() { finishStartup(); }
    @Override public void onError(WingError error) { finishStartup(); }
};

@Override public void onWindowFocusChanged(boolean hasFocus) {
    super.onWindowFocusChanged(hasFocus);
    if (hasFocus && !splashStarted && !startupFinished) {
        splashStarted = true;
        splash = WingSDK.appOpen();
        splash.load(this, splashListener);
    }
}

private void finishStartup() {
    if (startupFinished || isFinishing() || isDestroyed()) return;
    startupFinished = true;
    // 在这里接入项目自己的“启动完成 / 进入主页面”逻辑
}
```

将 `ActivityName.this` 替换为当前启动 Activity 的类名，例如 `SplashActivity.this`。`finishStartup()` 由 CP 实现具体业务跳转，示例保证它只执行一次。

开屏加载等待最多 6 秒；模块未就绪、没有配置或加载失败也会进入 `onError`，继续自己的启动流程即可。

## 2 接入说明

不需要添加 `onDestroy()` 释放代码。Wing 会在 Activity 销毁时取消该页面的加载等待，并清理未展示的开屏资源；示例中的页面状态判断会避免销毁后跳转。

如果启动页尚未销毁，但业务已决定跳过广告，请先设置 `startupFinished = true`，再调用 `splash.close()` 主动取消等待，具体见[进阶用法](ADVANCED_ADS.md)。

回调在主线程执行；后台没有配置开屏时返回 `WING-3001`。当前开屏不纳入标准收益事件。
