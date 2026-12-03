package com.threadswatcher

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/** Shared WebView setup so the login screen and the poller use the same cookies and browser identity. */
object Web {
    const val BASE = "https://www.threads.com"
    const val FB_BASE = "https://www.facebook.com"
    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(w: WebView) {
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        // Look like regular mobile Chrome rather than an embedded WebView.
        w.settings.userAgentString = w.settings.userAgentString.replace("; wv", "")
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
    }

    /** Desktop Chrome identity for reading public Facebook pages without logging in. */
    @SuppressLint("SetJavaScriptEnabled")
    fun configureDesktop(w: WebView) {
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.settings.blockNetworkImage = true
        w.settings.userAgentString = DESKTOP_UA
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
    }

    /**
     * Runs in the profile page. Collects links to this user's own posts ("/@user/post/CODE"),
     * which on the "replies" tab are the user's replies, plus each post's time and visible text.
     * __USER__ is replaced by a username already restricted to [a-z0-9._].
     */
    val EXTRACT_JS = """
        (function(u){
          function box(a){
            var b=a.closest('[data-pressable-container]'); if(b) return b;
            b=a; for(var k=0;k<8&&b.parentElement;k++){ b=b.parentElement; if((b.innerText||'').length>60) break; }
            return b;
          }
          var out=[], seen={};
          var as=document.querySelectorAll('a[href*="/post/"]');
          for(var i=0;i<as.length;i++){
            var h=as[i].getAttribute('href')||'';
            var m=h.match(/\/@([^\/?#]+)\/post\/([A-Za-z0-9_-]+)/);
            if(!m||m[1].toLowerCase()!==u||seen[m[2]]) continue;
            seen[m[2]]=1;
            var b=box(as[i]);
            var tm=as[i].querySelector('time')||(b&&b.querySelector('time'));
            var ts=tm?Date.parse(tm.getAttribute('datetime')||''):0;
            out.push({code:m[2],ts:isNaN(ts)?0:ts,text:((b&&b.innerText)||'').slice(0,500)});
          }
          return JSON.stringify({url:location.href,login:!!document.querySelector('input[type="password"]'),items:out});
        })('__USER__')
    """.trimIndent()

    /** Captures /api/graphql responses made as a public Facebook page hydrates and scrolls. */
    val FB_HOOK_JS = """
        (function(){
          if(window.__fbHooked) return;
          window.__fbHooked = true;
          window.__fbGql = [];
          function keep(txt){
            if(typeof txt==='string' && txt.indexOf('post_id')>=0 && window.__fbGql.length<25){
              window.__fbGql.push(txt);
            }
          }
          var origOpen = XMLHttpRequest.prototype.open;
          var origSend = XMLHttpRequest.prototype.send;
          XMLHttpRequest.prototype.open = function(m,u){ this.__fbUrl = String(u||''); return origOpen.apply(this,arguments); };
          XMLHttpRequest.prototype.send = function(){
            if(this.__fbUrl && this.__fbUrl.indexOf('/api/graphql')>=0){
              this.addEventListener('load', function(){ try{ keep(this.responseText); }catch(e){} });
            }
            return origSend.apply(this,arguments);
          };
          if(window.fetch){
            var origFetch = window.fetch;
            window.fetch = function(inp){
              var u = typeof inp==='string' ? inp : (inp && inp.url) || '';
              var p = origFetch.apply(this,arguments);
              if(u.indexOf('/api/graphql')>=0){
                p.then(function(r){ try{ r.clone().text().then(keep).catch(function(){}); }catch(e){} }).catch(function(){});
              }
              return p;
            };
          }
        })();
    """.trimIndent()

    /** Dismisses Facebook's logged-out login popup and scrolls to load additional posts. */
    val FB_SCROLL_JS = """
        (function(){
          var closeBtn = document.querySelector('[role="dialog"] [aria-label="關閉"], [role="dialog"] [aria-label="Close"]');
          if(closeBtn) try{ closeBtn.click(); }catch(e){}
          window.scrollBy(0, 1800);
        })();
    """.trimIndent()

    /**
     * Extracts public Facebook posts from embedded Relay <script type="application/json"> tags,
     * captured /api/graphql payloads, and a DOM [role="article"] fallback.
     */
    val FB_EXTRACT_JS = """
        (function(){
          var stories = {};
          function findText(s){
            var cs = s.comet_sections;
            var arr = [
              cs && cs.content && cs.content.story && cs.content.story.message && cs.content.story.message.text,
              cs && cs.content && cs.content.story && cs.content.story.comet_sections && cs.content.story.comet_sections.message && cs.content.story.comet_sections.message.story && cs.content.story.comet_sections.message.story.message && cs.content.story.comet_sections.message.story.message.text,
              cs && cs.content && cs.content.story && cs.content.story.comet_sections && cs.content.story.comet_sections.message_container && cs.content.story.comet_sections.message_container.story && cs.content.story.comet_sections.message_container.story.message && cs.content.story.comet_sections.message_container.story.message.text,
              s.message && s.message.text
            ];
            for(var i=0;i<arr.length;i++){ if(typeof arr[i]==='string' && arr[i].trim()) return arr[i].trim(); }
            var att = s.attached_story || (cs && cs.content && cs.content.story && cs.content.story.attached_story);
            var shared = (att && att.message && att.message.text) || '';
            if(shared && shared.trim()){
              var sa = (att && att.actors && att.actors[0] && att.actors[0].name) || '';
              return (sa ? '轉貼 ' + sa + '：\n' : '轉貼：\n') + shared.trim();
            }
            var a0 = (s.attachments && s.attachments[0]) || (cs && cs.content && cs.content.story && cs.content.story.attachments && cs.content.story.attachments[0]);
            var t = a0 && a0.styles && a0.styles.attachment && a0.styles.attachment.title_with_entities && a0.styles.attachment.title_with_entities.text;
            return typeof t==='string' ? t.trim() : '';
          }
          function findUrl(s){
            var d = s.wwwURL || s.url || s.permalink_url;
            if(typeof d==='string' && d.indexOf('http')===0) return d;
            var meta = s.comet_sections && s.comet_sections.context_layout && s.comet_sections.context_layout.story && s.comet_sections.context_layout.story.comet_sections && s.comet_sections.context_layout.story.comet_sections.metadata;
            if(Array.isArray(meta)){
              for(var i=0;i<meta.length;i++){
                var u = meta[i] && meta[i].story && meta[i].story.url;
                if(typeof u==='string' && u.indexOf('http')===0) return u;
              }
            }
            var tu = s.comet_sections && s.comet_sections.timestamp && s.comet_sections.timestamp.story && s.comet_sections.timestamp.story.url;
            return (typeof tu==='string' && tu.indexOf('http')===0) ? tu : '';
          }
          function findTime(s){
            if(typeof s.creation_time==='number' && s.creation_time>1000000000) return s.creation_time*1000;
            var meta = s.comet_sections && s.comet_sections.context_layout && s.comet_sections.context_layout.story && s.comet_sections.context_layout.story.comet_sections && s.comet_sections.context_layout.story.comet_sections.metadata;
            if(Array.isArray(meta)){
              for(var i=0;i<meta.length;i++){
                var ct = meta[i] && meta[i].story && meta[i].story.creation_time;
                if(typeof ct==='number' && ct>1000000000) return ct*1000;
              }
            }
            var tc = s.comet_sections && s.comet_sections.timestamp && s.comet_sections.timestamp.story && s.comet_sections.timestamp.story.creation_time;
            return (typeof tc==='number' && tc>1000000000) ? tc*1000 : 0;
          }
          function findAuthor(s){
            return (s.actors && s.actors[0] && s.actors[0].name) ||
              (s.comet_sections && s.comet_sections.context_layout && s.comet_sections.context_layout.story && s.comet_sections.context_layout.story.comet_sections && s.comet_sections.context_layout.story.comet_sections.actor_photo && s.comet_sections.context_layout.story.comet_sections.actor_photo.story && s.comet_sections.context_layout.story.comet_sections.actor_photo.story.actors && s.comet_sections.context_layout.story.comet_sections.actor_photo.story.actors[0] && s.comet_sections.context_layout.story.comet_sections.actor_photo.story.actors[0].name) || '';
          }
          function cleanUrl(raw, code){
            if(!raw) return 'https://www.facebook.com/' + code;
            try{
              var u = new URL(raw, 'https://www.facebook.com');
              var keep = new URLSearchParams();
              ['story_fbid','id','fbid','v','set'].forEach(function(k){ if(u.searchParams.has(k)) keep.set(k, u.searchParams.get(k)); });
              var qs = keep.toString();
              return 'https://www.facebook.com' + u.pathname + (qs ? '?' + qs : '');
            }catch(e){ return 'https://www.facebook.com/' + code; }
          }
          function walk(obj, depth){
            if(!obj || typeof obj!=='object' || depth>35) return;
            if(Array.isArray(obj)){ for(var i=0;i<obj.length;i++) walk(obj[i], depth+1); return; }
            if(obj.post_id && (obj.__typename==='Story' || obj.comet_sections || typeof obj.creation_time==='number')){
              var id = String(obj.post_id);
              var ts = findTime(obj), url = findUrl(obj), text = findText(obj), author = findAuthor(obj);
              var prev = stories[id];
              if(!prev || (!prev.ts && ts) || (!prev.text && text) || (!prev.url && url) || (!prev.author && author)){
                stories[id] = {
                  code: id,
                  ts: ts || (prev && prev.ts) || 0,
                  url: cleanUrl(url || (prev && prev.url) || '', id),
                  text: (text || (prev && prev.text) || '').slice(0, 500),
                  author: author || (prev && prev.author) || ''
                };
              }
              return;
            }
            var ks = Object.keys(obj);
            for(var j=0;j<ks.length;j++){
              var k = ks[j];
              if(k==='attached_story' || k==='feedback') continue;
              walk(obj[k], depth+1);
            }
          }
          var scripts = document.querySelectorAll('script[type="application/json"]');
          for(var i=0;i<scripts.length;i++){
            var t = scripts[i].textContent || '';
            if(t.indexOf('post_id')>=0){ try{ walk(JSON.parse(t), 0); }catch(e){} }
          }
          var gql = window.__fbGql || [];
          for(var g=0;g<gql.length;g++){
            var lines = gql[g].split('\n');
            for(var l=0;l<lines.length;l++){
              if(lines[l].trim()){ try{ walk(JSON.parse(lines[l]), 0); }catch(e){} }
            }
          }
          var out = Object.keys(stories).map(function(k){ return stories[k]; });
          if(!out.length){
            var seen = {};
            var arts = document.querySelectorAll('[role="article"]');
            for(var a=0;a<arts.length;a++){
              var art = arts[a];
              if(art.parentElement && art.parentElement.closest('[role="article"]')) continue;
              var links = art.querySelectorAll('a[href]');
              var code = '', href = '';
              for(var li=0;li<links.length;li++){
                var h = links[li].getAttribute('href') || '';
                if(h.indexOf('comment_id=')>=0) continue;
                var m = h.match(/\/posts\/(pfbid[A-Za-z0-9]+|\d+)/) || h.match(/\/(?:reel|videos)\/(\d+)/) || h.match(/[?&]story_fbid=([A-Za-z0-9]+)/);
                if(m){ code = m[1]; href = h; break; }
              }
              if(!code || seen[code]) continue;
              seen[code] = 1;
              out.push({ code: code, ts: 0, url: cleanUrl(href, code), text: (art.innerText||'').trim().slice(0, 500), author: '' });
            }
          }
          var pn = (document.title || '').replace(/\s*[\|–-]\s*Facebook\s*$/i, '').trim();
          if(/^(facebook|登入\s*facebook|log in or sign up|log into facebook)$/i.test(pn)) pn = '';
          var login = out.length===0 && (/\/(login|checkpoint)/i.test(location.href) || (!!document.querySelector('input[type="password"]') && !pn));
          return JSON.stringify({ url: location.href, pageName: pn, login: login, items: out });
        })()
    """.trimIndent()

    /**
     * Fetches a public Facebook Page's latest timeline posts via Meta's official Page Plugin
     * (/plugins/page.php) using plain HTTP. Returns a JSON string matching FB_EXTRACT_JS format,
     * or null if the target is not exposed via the Page Plugin (so the caller can fall back to WebView).
     */
    fun fetchFacebookPluginJson(target: String): String? {
        val pageHref = "$FB_BASE/$target"
        val encoded = URLEncoder.encode(pageHref, "UTF-8")
        val pluginUrl = "$FB_BASE/plugins/page.php?href=$encoded&tabs=timeline&width=500&height=1500"
        val conn = (URL(pluginUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", DESKTOP_UA)
            setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            setRequestProperty("Accept-Language", "zh-TW,zh;q=0.9,en;q=0.8")
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            val html = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val obj = extractPluginObject(html) ?: return null
            val posts = obj.optJSONArray("timelinePosts") ?: return null
            val pageName = obj.optString("pageName", "").trim()
            if (posts.length() == 0 && pageName.isEmpty()) return null

            val outItems = JSONArray()
            val seen = HashSet<String>()
            for (i in 0 until posts.length()) {
                val p = posts.optJSONObject(i) ?: continue
                val text = pluginPostText(p).take(500)
                val ct = p.optLong("createdTime", 0L)
                val ts = if (ct > 1_000_000_000L) ct * 1000L else 0L
                val photo = p.optString("photoURL", "")
                val code = if (ct > 1_000_000_000L) "ct_$ct" else "h_${sha1Short("$text\n$photo")}"
                if (!seen.add(code)) continue
                outItems.put(
                    JSONObject()
                        .put("code", code)
                        .put("ts", ts)
                        .put("text", text)
                        .put("url", pageHref)
                        .put("author", pageName.ifBlank { target })
                )
            }
            JSONObject()
                .put("url", pageHref)
                .put("pageName", pageName)
                .put("login", false)
                .put("items", outItems)
                .toString()
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun extractPluginObject(html: String): JSONObject? {
        val idx = html.indexOf("\"timelinePosts\":")
        if (idx < 0) return null
        var start = -1
        var depth = 0
        var inStr = false
        var i = idx - 1
        while (i >= 0) {
            val ch = html[i]
            if (ch == '"' && (i == 0 || html[i - 1] != '\\')) inStr = !inStr
            if (!inStr) {
                if (ch == '}') depth++
                else if (ch == '{') {
                    if (depth == 0) {
                        start = i
                        break
                    }
                    depth--
                }
            }
            i--
        }
        if (start < 0) return null
        depth = 0
        inStr = false
        var esc = false
        var end = -1
        for (j in start until html.length) {
            val ch = html[j]
            if (inStr) {
                if (esc) esc = false
                else if (ch == '\\') esc = true
                else if (ch == '"') inStr = false
            } else {
                if (ch == '"') inStr = true
                else if (ch == '{') depth++
                else if (ch == '}') {
                    depth--
                    if (depth == 0) {
                        end = j + 1
                        break
                    }
                }
            }
        }
        if (end < 0) return null
        return try {
            JSONObject(html.substring(start, end))
        } catch (_: Exception) {
            null
        }
    }

    private fun pluginPostText(p: JSONObject): String {
        val msg = p.optString("message", "").trim()
        if (msg.isNotEmpty() && msg != "null") return msg
        val att = p.opt("attachedStory")
        if (att is JSONObject) {
            val shared = att.optString("message", "").ifBlank { att.optString("text", "") }.trim()
            val author = att.optString("authorName", "").ifBlank { att.optString("author", "") }.trim()
            if (shared.isNotEmpty()) return (if (author.isNotEmpty()) "轉貼 $author：\n" else "轉貼：\n") + shared
        } else if (att is String && att.isNotBlank() && att != "null") {
            return "轉貼：\n${att.trim()}"
        }
        val linkTitle = p.optString("linkTitle", "").trim()
        val linkDomain = p.optString("linkDomain", "").trim()
        if (linkTitle.isNotEmpty() && linkTitle != "null") {
            return if (linkDomain.isNotEmpty() && linkDomain != "null") "$linkTitle ($linkDomain)" else linkTitle
        }
        return ""
    }

    private fun sha1Short(s: String): String {
        val bytes = MessageDigest.getInstance("SHA-1").digest(s.toByteArray(Charsets.UTF_8))
        return bytes.take(8).joinToString("") { "%02x".format(it) }
    }
}
