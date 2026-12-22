/* 梦音 Muysic · 洛雪自定义源协议兼容层（仅实现移动端公开协议的最小运行环境） */
(function () {
  if (globalThis.lx) return;

  var state = {
    inited: null,
    updateAlert: null,
    pending: null
  };
  var handlers = Object.create(null);
  var timers = Object.create(null);
  var timerSeq = 1;

  function errorText(err) {
    if (!err) return '未知错误';
    if (typeof err === 'string') return err;
    if (err.message) return String(err.message);
    try { return JSON.stringify(err); } catch (e) { return String(err); }
  }

  function LXBuffer(base64) {
    this.__base64 = base64 || '';
  }
  LXBuffer.prototype.toString = function (format) {
    return __moyin_buf_to_string(this.__base64, format || 'utf8');
  };
  LXBuffer.prototype.toJSON = function () {
    return this.__base64;
  };

  function asBuffer(value) {
    if (value instanceof LXBuffer) return value;
    if (typeof value === 'string') return new LXBuffer(__moyin_buf_from(value, 'utf8'));
    if (value && typeof value.__base64 === 'string') return new LXBuffer(value.__base64);
    if (value && typeof value.byteLength === 'number' && typeof ArrayBuffer !== 'undefined' && value.buffer) {
      var arr = [];
      var bytes = new Uint8Array(value.buffer, value.byteOffset || 0, value.byteLength);
      for (var i = 0; i < bytes.length; i++) arr.push(bytes[i]);
      return new LXBuffer(__moyin_buf_from(JSON.stringify(arr), 'array'));
    }
    if (Array.isArray(value) || (value && typeof value.length === 'number')) {
      var list = [];
      for (var j = 0; j < value.length; j++) list.push(Number(value[j]) & 255);
      return new LXBuffer(__moyin_buf_from(JSON.stringify(list), 'array'));
    }
    return new LXBuffer('');
  }

  var bufferUtil = {
    from: function (data, format) {
      if (data instanceof LXBuffer) return data;
      if (typeof data === 'string') return new LXBuffer(__moyin_buf_from(data, format || 'utf8'));
      return asBuffer(data);
    },
    bufToString: function (buffer, format) {
      var b64 = buffer && buffer.__base64 !== undefined ? buffer.__base64 : asBuffer(buffer).__base64;
      return __moyin_buf_to_string(b64 || '', format || 'utf8');
    },
    isBuffer: function (value) { return value instanceof LXBuffer; }
  };

  var cryptoUtil = {
    md5: function (input) {
      return __moyin_md5(String(input == null ? '' : input));
    },
    randomBytes: function (size) {
      return __moyin_random(Math.max(0, Number(size) || 0));
    },
    aesEncrypt: function (buffer, mode, key, iv) {
      var dataB64 = asBuffer(buffer).__base64;
      var keyText = key instanceof LXBuffer ? bufferUtil.bufToString(key, 'utf8') : String(key == null ? '' : key);
      var ivText = iv instanceof LXBuffer ? bufferUtil.bufToString(iv, 'utf8') : String(iv == null ? '' : iv);
      var result = __moyin_aes_encrypt(dataB64, String(mode || ''), keyText, ivText);
      return new LXBuffer(result || '');
    }
  };

  var httpSeq = 1;
  var httpPending = Object.create(null);

  function deliverHttp(id, resultText) {
    var item = httpPending[id];
    if (!item) return;
    delete httpPending[id];
    if (item.cancelled) return;
    var result;
    try {
      result = JSON.parse(String(resultText || '{}'));
    } catch (e) {
      result = { error: errorText(e), status: 0, headers: {}, body: '' };
    }
    var err = result && result.error ? new Error(String(result.error)) : null;
    var resp = {
      status: result && result.status ? result.status : 0,
      statusCode: result && result.status ? result.status : 0,
      headers: (result && result.headers) || {},
      body: (result && result.body) || ''
    };
    if (typeof item.callback === 'function') {
      try {
        item.callback(err, resp, resp.body);
      } catch (e) {
        console.error('[moyin] request callback error: ' + errorText(e));
      }
    }
  }
  globalThis.__moyin_deliver_http = deliverHttp;

  function lxRequest(url, options, callback) {
    // 原生异步桥接：并发请求不阻塞 QuickJS 线程，Promise.race / 定时器可真正并发。
    if (typeof __moyin_http_async === 'function') {
      var id = String(httpSeq++);
      httpPending[id] = { callback: callback, cancelled: false };
      try {
        __moyin_http_async(id, String(url), JSON.stringify(options || {}));
      } catch (e) {
        deliverHttp(id, JSON.stringify({ error: errorText(e), status: 0, headers: {}, body: '' }));
      }
      return function cancel() {
        var item = httpPending[id];
        if (item) {
          item.cancelled = true;
          delete httpPending[id];
        }
        try {
          if (typeof __moyin_http_cancel === 'function') __moyin_http_cancel(id);
        } catch (e) {}
      };
    }
    var result;
    try {
      var text = __moyin_http(String(url), JSON.stringify(options || {}));
      result = JSON.parse(String(text || '{}'));
    } catch (e) {
      result = { error: errorText(e), status: 0, headers: {}, body: '' };
    }
    var err = result && result.error ? new Error(String(result.error)) : null;
    var resp = {
      status: result && result.status ? result.status : 0,
      statusCode: result && result.status ? result.status : 0,
      headers: (result && result.headers) || {},
      body: (result && result.body) || ''
    };
    if (typeof callback === 'function') {
      try {
        callback(err, resp, resp.body);
      } catch (e) {
        console.error('[moyin] request callback error: ' + errorText(e));
      }
    }
    return function cancel() {};
  }

  globalThis.lx = {
    version: '2.0.0',
    env: 'mobile',
    currentScriptInfo: JSON.parse(String(globalThis.__moyin_script_info_json || '{}')),
    EVENT_NAMES: {
      request: 'request',
      inited: 'inited',
      updateAlert: 'updateAlert'
    },
    on: function (event, handler) {
      if (typeof event === 'string' && typeof handler === 'function') {
        handlers[event] = handler;
      }
    },
    send: function (event, data) {
      try {
        if (event === 'inited') {
          state.inited = data || {};
        } else if (event === 'updateAlert') {
          state.updateAlert = data || {};
        }
      } catch (e) {
        console.error('[moyin] send error: ' + errorText(e));
      }
    },
    request: lxRequest,
    utils: {
      buffer: bufferUtil,
      crypto: cryptoUtil
    }
  };

  globalThis.Buffer = bufferUtil;
  globalThis.setTimeout = function (fn, ms) {
    var id = timerSeq++;
    if (typeof fn === 'function') {
      timers[id] = { fn: fn, due: Date.now() + Math.max(0, Number(ms) || 0) };
    }
    return id;
  };
  globalThis.clearTimeout = function (id) {
    delete timers[id];
  };
  globalThis.setInterval = function () {
    return -1;
  };
  globalThis.clearInterval = function () {};

  function fireDueTimers(now) {
    for (var id in timers) {
      if (!Object.prototype.hasOwnProperty.call(timers, id)) continue;
      var item = timers[id];
      if (item && item.due <= now) {
        delete timers[id];
        try { item.fn(); } catch (e) { console.error('[moyin] timer error: ' + errorText(e)); }
      }
    }
  }

  globalThis.__moyin_invoke = function (action, source, infoJson) {
    state.pending = { done: false, valueJson: 'null', error: null };
    try {
      var handler = handlers.request;
      if (typeof handler !== 'function') {
        throw new Error('脚本未注册 request 事件');
      }
      var info = JSON.parse(String(infoJson || '{}'));
      var ret = handler({ source: String(source), action: String(action), info: info });
      if (ret && typeof ret.then === 'function') {
        ret.then(function (value) {
          var json = 'null';
          try { json = JSON.stringify(value === undefined ? null : value); } catch (e) { json = JSON.stringify(String(value)); }
          state.pending.done = true;
          state.pending.valueJson = json;
        }, function (err) {
          state.pending.done = true;
          state.pending.error = errorText(err);
        });
      } else {
        var syncJson = 'null';
        try { syncJson = JSON.stringify(ret === undefined ? null : ret); } catch (e) { syncJson = JSON.stringify(String(ret)); }
        state.pending.done = true;
        state.pending.valueJson = syncJson;
      }
    } catch (e) {
      state.pending.done = true;
      state.pending.error = errorText(e);
    }
    return 'ok';
  };

  globalThis.__moyin_tick = function () {
    try { fireDueTimers(Date.now()); } catch (e) {}
    var out = {
      hasRequest: typeof handlers.request === 'function',
      inited: state.inited,
      updateAlert: state.updateAlert,
      pending: state.pending
    };
    try {
      return JSON.stringify(out);
    } catch (e) {
      return JSON.stringify({ hasRequest: typeof handlers.request === 'function', inited: null, pending: { done: true, valueJson: 'null', error: errorText(e) } });
    }
  };
})();
