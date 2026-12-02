// 页面内助手：统计节点/堆、折叠老消息、恢复滚动位置
(function () {
  if (window.__dshg) return;

  var state = { lastMutation: Date.now(), folded: [] };

  try {
    new MutationObserver(function () { state.lastMutation = Date.now(); })
      .observe(document.documentElement, { childList: true, subtree: true });
  } catch (e) {}

  // 找“消息列表容器”：子节点多 + 可滚动的元素里评分最高的
  function findList() {
    var best = null, bestScore = 0;
    var nodes = document.querySelectorAll('div,main,section,ul,ol');
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      var n = el.children.length;
      if (n < 15) continue;
      var score = n * (el.scrollHeight > el.clientHeight + 20 ? 2 : 1);
      if (score > bestScore) { bestScore = score; best = el; }
    }
    return best;
  }

  window.__dshg = {
    stats: function () {
      var list = findList();
      var nodes = list ? list.children.length : 0;
      var heap = (performance.memory && performance.memory.usedJSHeapSize) || 0;
      var sc = document.scrollingElement || document.documentElement;
      return {
        nodes: nodes,
        heap: heap,
        scroll: sc ? sc.scrollTop : 0,
        idleMs: Date.now() - state.lastMutation
      };
    },

    // 只隐藏 DOM（不删除），React 不会崩
    fold: function (keep) {
      var list = findList();
      if (!list) return 0;
      var kids = list.children;
      var cut = kids.length - (keep || 200);
      if (cut <= 0) return 0;
      var done = 0;
      for (var i = 0; i < cut; i++) {
        var el = kids[i];
        if (!el || el.style.display === 'none') continue;
        el.setAttribute('data-dshg-hidden', '1');
        el.style.display = 'none';
        state.folded.push(el);
        done++;
      }
      return done;
    },

    unfold: function () {
      var n = state.folded.length;
      for (var i = 0; i < n; i++) {
        var el = state.folded[i];
        if (!el) continue;
        el.style.display = '';
        el.removeAttribute('data-dshg-hidden');
      }
      state.folded = [];
      return n;
    },

    restore: function (y) {
      var sc = document.scrollingElement || document.documentElement;
      if (sc && typeof y === 'number' && y > 0) sc.scrollTop = y;
    }
  };
})();
