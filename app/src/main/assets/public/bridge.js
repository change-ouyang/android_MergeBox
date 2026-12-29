// MergeBox 轻量 Capacitor 兼容层：把原 Capacitor 插件调用转成原生桥
// 让 www/ 下的页面源码保持原样，不需要为合并包改动一行 JS。
(function () {
  "use strict";

  var seq = 1;
  var pending = {};

  function call(plugin, method, args) {
    return new Promise(function (resolve, reject) {
      var id = String(seq++);
      pending[id] = { resolve: resolve, reject: reject };
      try {
        window.__MergeBoxNative.call(plugin, method, JSON.stringify(args || {}), id);
      } catch (e) {
        delete pending[id];
        reject(e);
      }
    });
  }

  window.__mergeBoxCallback = function (id, ok, payload) {
    var p = pending[id];
    if (!p) return;
    delete pending[id];
    if (ok) {
      p.resolve(payload == null ? {} : payload);
    } else {
      var msg = (payload && payload.message) || String(payload || "native error");
      p.reject(new Error(msg));
    }
  };

  function pluginObj(name, methods) {
    var o = {};
    methods.forEach(function (m) {
      o[m] = function (args) { return call(name, m, args); };
    });
    return o;
  }

  window.Capacitor = {
    isNativePlatform: function () { return true; },
    getPlatform: function () { return "android"; },
    Plugins: {
      SpeedService: pluginObj("SpeedService", [
        "resolveMigu", "rejectMigu", "openExternal", "prepPermissions",
        "batteryExempt", "enable", "disable", "pumpStart", "pumpStop",
        "pumpDrain", "pumpStats", "armPump", "disarmPump",
        "detachToHome", "clearDetached"
      ]),
      Share: pluginObj("Share", ["share"]),
      App: {
        exitApp: function (args) { return call("App", "exitApp", args); },
        getInfo: function (args) { return call("App", "getInfo", args); },
        // backButton 是事件订阅而非一次性调用：登记回调供 Activity.onBackPressed 触发
        addListener: function (event, cb) {
          if (event === "backButton") {
            window.__mergeBoxBackHandler = cb;
          }
          return Promise.resolve({});
        }
      }
    }
  };
})();
