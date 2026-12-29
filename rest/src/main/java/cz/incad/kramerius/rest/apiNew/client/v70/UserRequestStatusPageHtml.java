package cz.incad.kramerius.rest.apiNew.client.v70;

import cz.incad.kramerius.Constants;
import cz.incad.kramerius.utils.conf.KConfiguration;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/** Shared, overridable Markdown view for public bearer-link status pages. */
public final class UserRequestStatusPageHtml {
    private static final String DEFAULT_TEMPLATE = "/templates/user-request-status.md";
    private static final String DEFAULT_MESSAGES = "/templates/user-request-status-cs.properties";
    private static final String TEMPLATE_CONFIG = "userrequests.status.template";

    private UserRequestStatusPageHtml() { }

    public static String render(Locale locale) {
        Locale requested = locale == null ? Locale.forLanguageTag("cs") : locale;
        String language = requested.getLanguage().isEmpty() ? "cs" : requested.getLanguage();
        Properties messages = loadMessages(language);
        String markdown = loadTemplate(language);
        Map<String, String> fragments = fragments(messages);
        for (Map.Entry<String, String> entry : fragments.entrySet()) {
            markdown = markdown.replace("{{" + entry.getKey() + "}}", entry.getValue());
        }
        String content = HtmlRenderer.builder().build().render(Parser.builder().build().parse(markdown));
        return "<!doctype html><html lang=\"" + escape(language) + "\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><meta name=\"color-scheme\" content=\"light\">"
                + "<title>" + escape(messages.getProperty("page.title", "Export status")) + "</title><style>"
                + ":root{font:16px/1.5 system-ui,-apple-system,BlinkMacSystemFont,'Segoe UI',sans-serif;color:#1f2937;background:#f3f5f8}"
                + "*{box-sizing:border-box}[hidden]{display:none!important}body{margin:0;padding:clamp(1rem,5vw,3rem)}"
                + ".card{max-width:48rem;margin:5vh auto 0;padding:clamp(1.25rem,4vw,2.25rem);background:#fff;border:1px solid #e1e6ed;border-radius:20px;box-shadow:0 12px 36px #172b4d12}"
                + ".brandline{display:flex;align-items:center;gap:.65rem;color:#526174;font-size:.92rem;font-weight:650}.brandmark{display:grid;place-items:center;width:2rem;height:2rem;border-radius:9px;background:#1f5b8f;color:#fff;font-weight:750}"
                + ".source{display:none;align-items:center;gap:.6rem;margin-left:auto;padding:.35rem .65rem;border:1px solid #e1e6ed;border-radius:999px;color:#374151;font-size:.84rem;font-weight:600}.source.visible{display:flex}"
                + ".source-icon{width:auto;max-width:5rem;height:2rem;border-radius:3px;object-fit:contain;background:#fff}.source-fallback{width:2rem;height:2rem;border-radius:3px;display:grid;place-items:center;background:#e8eef5;color:#324b64;font-size:.68rem}"
                + "h1{margin:1.7rem 0 1rem;font-size:clamp(1.55rem,4vw,2rem);line-height:1.2;letter-spacing:-.025em}.status{display:flex;align-items:center;gap:.7rem;padding:.85rem 1rem;border-radius:12px;background:#f4f6f8;color:#344054;font-weight:650}"
                + ".status-icon{font-size:1.25rem}.status.running{background:#edf5ff;color:#174e83}.status.running .status-icon{display:none}.progress-track{display:none;position:relative;overflow:hidden;flex:1;min-width:5rem;height:.42rem;border-radius:999px;background:#d6e5f4}.status.running .progress-track{display:block}.progress-bar{position:absolute;top:0;left:-42%;width:42%;height:100%;border-radius:999px;background:#2878b8;animation:status-progress 1.35s ease-in-out infinite}@keyframes status-progress{from{left:-42%}to{left:100%}}@media(prefers-reduced-motion:reduce){.progress-bar{left:25%;animation:none}}.status.success{background:#edf8f1;color:#17633a}.status.failed{background:#fff0ef;color:#a52a21}.status.waiting{background:#f4f6f8;color:#344054}"
                + ".metadata{margin-top:1.25rem;padding:1.2rem 1.25rem;border:1px solid #e1e6ed;border-radius:14px;background:#fff}.eyebrow{margin:0 0 .35rem;color:#667085;font-size:.72rem;font-weight:750;letter-spacing:.09em;text-transform:uppercase}"
                + ".metadata h2{margin:0 0 1rem;font-size:1.35rem;line-height:1.3;letter-spacing:-.015em}.metadata h2 a{color:#1f5b8f;text-decoration:underline;text-underline-offset:.14em}.metadata h2 a:hover{color:#174a76}dl{display:grid;gap:.55rem;margin:0}.meta-row{display:grid;grid-template-columns:minmax(7.5rem,10rem) 1fr;gap:.55rem 1rem}dt{color:#667085}dd{margin:0;color:#263445;font-weight:550}"
                + ".actions{display:flex;flex-wrap:wrap;gap:.7rem;margin-top:1.3rem}.button{display:inline-flex;align-items:center;justify-content:center;min-height:2.7rem;padding:.65rem 1rem;border-radius:9px;background:#1f5b8f;color:#fff;text-decoration:none;font-weight:700}.button:hover{background:#174a76}.button.disabled{background:#98a6b5;color:#fff;cursor:wait;pointer-events:none}.download-progress{flex-basis:100%;padding:1rem 1.1rem;border:1px solid #d6e5f4;border-radius:12px;background:linear-gradient(135deg,#f5f9fd,#edf5fc);color:#344054}.download-progress-head{display:flex;align-items:baseline;justify-content:space-between;gap:1rem}.download-progress-text{font-size:.9rem;color:#526174}.download-progress-count{color:#174e83;font-size:1.45rem;font-weight:750;font-variant-numeric:tabular-nums;white-space:nowrap}.download-progress progress{display:block;width:100%;height:.7rem;margin-top:.65rem;accent-color:#2878b8}"
                + "@media(max-width:520px){.card{margin:.5rem auto 0;border-radius:15px}.meta-row{grid-template-columns:1fr;gap:0;margin-bottom:.65rem}.meta-row:last-child{margin-bottom:0}.source{font-size:.76rem}}"
                + "</style></head><body><main class=\"card\">" + content + "</main>"
                + script(messages) + "</body></html>";
    }

    public static String message(Locale locale, String key) {
        return loadMessages(locale == null ? "cs" : locale.getLanguage()).getProperty(key, key);
    }

    public static String workUrl(String client, String pid) {
        if (client == null || client.trim().isEmpty() || pid == null || pid.trim().isEmpty()) return null;
        try {
            String base = client.trim();
            while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
            URI uri = URI.create(base);
            if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme())) || uri.getHost() == null) return null;
            return base + "/uuid/" + pid;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Map<String, String> fragments(Properties p) {
        Map<String, String> values = new LinkedHashMap<String, String>();
        values.put("brand", "<div class=\"brandline\"><span class=\"brandmark\" aria-hidden=\"true\">K</span><span>Kramerius</span>"
                + "<div id=\"source\" class=\"source\"><span id=\"source-fallback\" class=\"source-fallback\"></span>"
                + "<img id=\"source-icon\" class=\"source-icon\" alt=\"\" hidden><span id=\"source-name\"></span></div></div>");
        values.put("page_title", "<h1>" + escape(p.getProperty("page.title", "Export status")) + "</h1>");
        values.put("status", "<div id=\"status\" class=\"status waiting\" role=\"status\" aria-live=\"polite\"><span id=\"status-icon\" class=\"status-icon\" aria-hidden=\"true\">◷</span><span id=\"label\">"
                + escape(p.getProperty("page.loading", "Loading request status…")) + "</span><span class=\"progress-track\" aria-hidden=\"true\"><span class=\"progress-bar\"></span></span></div>");
        values.put("metadata", "<section id=\"metadata\" class=\"metadata\" hidden><p class=\"eyebrow\">" + escape(p.getProperty("metadata.heading", "Exported work")) + "</p><h2><a id=\"work-link\" rel=\"noopener\" target=\"_blank\"><span id=\"document-title\"></span></a></h2><dl>"
                + row("author", p) + row("publisher", p) + row("place", p) + row("year", p) + "</dl></section>");
        values.put("download", "<div class=\"actions\"><a id=\"download\" class=\"button\" href=\"#\" hidden>" + escape(p.getProperty("download.label", "Download file")) + "</a>"
                + "<div id=\"download-progress\" class=\"download-progress\" role=\"status\" aria-live=\"polite\" hidden><div class=\"download-progress-head\"><span id=\"download-progress-text\" class=\"download-progress-text\"></span><strong id=\"download-progress-count\" class=\"download-progress-count\">0 B</strong></div><progress id=\"download-progress-bar\" max=\"100\" value=\"0\"></progress></div></div>");
        return values;
    }

    private static String row(String key, Properties p) {
        return "<div id=\"" + key + "-row\" class=\"meta-row\" hidden><dt>" + escape(p.getProperty("metadata." + key, key)) + "</dt><dd id=\"" + key + "\"></dd></div>";
    }

    private static String script(Properties p) {
        Map<String, String> js = new LinkedHashMap<String, String>();
        for (String key : p.stringPropertyNames()) js.put(key, p.getProperty(key));
        String serialized = new org.json.JSONObject(js).toString().replace("</", "<\\/");
        return "<script>(function(){const messages=" + serialized + ";const byId=id=>document.getElementById(id);const label=byId('label'),status=byId('status'),statusIcon=byId('status-icon');"
                + "const metadata=byId('metadata'),title=byId('document-title'),workLink=byId('work-link'),download=byId('download');const source=byId('source'),sourceName=byId('source-name'),sourceIcon=byId('source-icon'),sourceFallback=byId('source-fallback');let metadataRequested=false;"
                + "function setRow(r,v,x){const row=byId(r),el=byId(v);el.textContent=x||'';row.hidden=!x}function renderMetadata(d){if(d.metadata){title.textContent=d.metadata.title||'';setRow('author-row','author',d.metadata.author);setRow('publisher-row','publisher',d.metadata.publisher);setRow('place-row','place',d.metadata.publicationPlace);setRow('year-row','year',d.metadata.year);metadata.hidden=!(d.metadata.title||d.metadata.author||d.metadata.publisher||d.metadata.publicationPlace||d.metadata.year);if(d.workUrl)workLink.href=d.workUrl;else workLink.removeAttribute('href')}"
                + "if(d.sourceName){sourceName.textContent=d.sourceName;sourceFallback.textContent=(d.sourceAcronym||d.sourceName).slice(0,3).toUpperCase();source.classList.add('visible');if(d.sourceIconUrl){sourceIcon.src=d.sourceIconUrl;sourceIcon.hidden=false;sourceFallback.hidden=true;sourceIcon.onerror=function(){sourceIcon.hidden=true;sourceFallback.hidden=false}}}}"
                + "function renderStatus(d){label.textContent=d.label||(messages['status.unavailable']||'');const cls=({PLANNED:'waiting',QUEUED:'waiting',PENDING:'waiting',RUNNING:'running',STARTED:'running',FAILED:'failed',ERROR:'failed',SUCCESS:'success',SUCCESSED:'success',SUCCEEDED:'success',FINISHED:'success',COMPLETED:'success',CANCELLED:'failed',CANCELED:'failed'})[d.status]||'waiting';status.className='status '+cls;statusIcon.textContent=({PLANNED:'◷',QUEUED:'◷',PENDING:'◷',RUNNING:'↻',STARTED:'↻',FAILED:'×',ERROR:'×',SUCCESS:'✓',SUCCESSED:'✓',SUCCEEDED:'✓',FINISHED:'✓',COMPLETED:'✓',CANCELLED:'○',CANCELED:'○'})[d.status]||'•';"
                + "if(download){if(d.available===true&&d.downloadUrl&&d.terminal&&['SUCCESS','SUCCESSED','SUCCEEDED','FINISHED','COMPLETED'].indexOf(d.status)>=0){download.href=d.downloadUrl;download.hidden=false}else download.hidden=true}renderMetadata(d)}"
                + "function poll(){fetch(window.location.pathname+'/data'+(metadataRequested?'':'?includeMetadata=true'),{cache:'no-store',credentials:'omit'}).then(r=>{if(!r.ok)throw new Error();return r.json()}).then(d=>{metadataRequested=true;renderStatus(d);const completed=['SUCCESS','SUCCESSED','SUCCEEDED','FINISHED','COMPLETED'].indexOf(d.status)>=0;if(!d.terminal)setTimeout(poll,5000);else if(completed)setTimeout(poll,30000)}).catch(()=>{label.textContent=messages['status.loadError']||'';status.className='status waiting';statusIcon.textContent='!';setTimeout(poll,10000)})}poll();"
                + downloadLoginScript() + "})();</script>";
    }

    private static String downloadLoginScript() {
        return "const apiBase=window.location.pathname.split('/userrequests/status/')[0];"
                + "const callbackUri=window.location.origin+window.location.pathname;const stateKey='kramerius.status.login.state',urlKey='kramerius.status.download.url';"
                + "const downloadProgress=byId('download-progress'),downloadProgressText=byId('download-progress-text'),downloadProgressCount=byId('download-progress-count'),downloadProgressBar=byId('download-progress-bar'),downloadLabel=download?download.textContent:'';"
                + "function setDownloadBusy(busy){if(!download)return;download.classList.toggle('disabled',busy);download.setAttribute('aria-disabled',busy?'true':'false');download.tabIndex=busy?-1:0;download.textContent=busy?(messages['download.inProgress']||'Downloading…'):downloadLabel}"
                + "function formatBytes(bytes){if(bytes<1024)return bytes+' B';const units=['kB','MB','GB','TB'];let value=bytes/1024,index=0;while(value>=1024&&index<units.length-1){value/=1024;index++}return value.toFixed(value>=100?0:1)+' '+units[index]}"
                + "function startDownload(blob,response){const objectUrl=URL.createObjectURL(blob);const link=document.createElement('a');link.href=objectUrl;const disposition=response.headers.get('Content-Disposition')||'';const filename=disposition.match(/filename=\"?([^\";]+)\"?/i);link.download=filename?filename[1]:'export';document.body.appendChild(link);link.click();link.remove();setTimeout(()=>URL.revokeObjectURL(objectUrl),60000)}"
                + "function finishDownload(blob,response){startDownload(blob,response);download.hidden=true;downloadProgress.hidden=true}"
                + "async function downloadWithToken(token,url){setDownloadBusy(true);downloadProgress.hidden=false;downloadProgressCount.textContent='0 B';downloadProgressText.textContent=messages['download.progress.start']||'Downloading file…';const response=await fetch(url,{headers:{Authorization:'Bearer '+token},cache:'no-store'});if(!response.ok)throw new Error('Download request failed');const total=Number(response.headers.get('Content-Length'))||0;const reader=response.body&&response.body.getReader?response.body.getReader():null;if(!reader){const blob=await response.blob();downloadProgressCount.textContent=formatBytes(blob.size);downloadProgressText.textContent=messages['download.progress.unknown']||'Downloaded';finishDownload(blob,response);return}let loaded=0;const chunks=[];if(total){downloadProgressBar.max=total;downloadProgressBar.value=0}else{downloadProgressBar.removeAttribute('value')}while(true){const part=await reader.read();if(part.done)break;chunks.push(part.value);loaded+=part.value.byteLength;downloadProgressCount.textContent=formatBytes(loaded);if(total){downloadProgressBar.value=loaded;downloadProgressText.textContent=(messages['download.progress']||'of {total} ({percent}%)').replace('{total}',formatBytes(total)).replace('{percent}',Math.min(100,Math.floor(loaded*100/total)))}else{downloadProgressText.textContent=messages['download.progress.unknown']||'Downloaded'}}downloadProgressText.textContent=messages['download.progress.preparing']||'Download received. Preparing file…';finishDownload(new Blob(chunks,{type:response.headers.get('Content-Type')||'application/octet-stream'}),response)}"
                + "async function finishLogin(){const params=new URLSearchParams(window.location.search),code=params.get('code');if(!code)return;const expected=sessionStorage.getItem(stateKey);if(!expected||params.get('state')!==expected){sessionStorage.removeItem(stateKey);label.textContent=messages['download.loginError']||'';return}sessionStorage.removeItem(stateKey);history.replaceState(null,'',callbackUri);try{const url=new URL(apiBase+'/user/auth/token',window.location.origin);url.searchParams.set('code',code);url.searchParams.set('redirect_uri',callbackUri);const response=await fetch(url.toString(),{cache:'no-store'});if(!response.ok)throw new Error('Token exchange failed');const credentials=await response.json();const downloadUrl=sessionStorage.getItem(urlKey);sessionStorage.removeItem(urlKey);if(!credentials.access_token||!downloadUrl)throw new Error('Missing download credentials');await downloadWithToken(credentials.access_token,downloadUrl)}catch(e){setDownloadBusy(false);downloadProgress.hidden=true;label.textContent=messages['download.loginError']||''}}"
                + "if(download)download.addEventListener('click',function(event){event.preventDefault();if(!download.href||download.href==='#')return;const state=(window.crypto&&crypto.randomUUID)?crypto.randomUUID():String(Date.now())+String(Math.random()).slice(2);sessionStorage.setItem(stateKey,state);sessionStorage.setItem(urlKey,download.href);const loginUrl=new URL(apiBase+'/user/auth/login',window.location.origin);loginUrl.searchParams.set('redirect_uri',callbackUri);loginUrl.searchParams.set('state',state);window.location.assign(loginUrl.toString())});finishLogin();";
    }

    private static String loadTemplate(String language) {
        Path configured = configuredTemplate();
        if (configured != null) {
            Path localized = localizedPath(configured, language);
            if (Files.isRegularFile(localized)) return read(localized);
            if (Files.isRegularFile(configured)) return read(configured);
        }
        String resource = "/templates/user-request-status-" + safeLanguage(language) + ".md";
        String text = resource(resource);
        return text != null && !text.trim().isEmpty() ? text : resource(DEFAULT_TEMPLATE);
    }

    private static Properties loadMessages(String language) {
        Properties result = new Properties();
        Properties defaults = loadProperties(DEFAULT_MESSAGES);
        result.putAll(defaults);
        String localizedResource = "/templates/user-request-status-" + safeLanguage(language) + ".properties";
        result.putAll(loadProperties(localizedResource));
        Path configured = configuredTemplate();
        if (configured != null) {
            Path external = localizedPropertiesPath(configured, language);
            if (!Files.isRegularFile(external)) external = siblingProperties(configured);
            if (Files.isRegularFile(external)) readProperties(external, result);
        }
        return result;
    }

    private static Path configuredTemplate() {
        String configured = KConfiguration.getInstance().getConfiguration().getString(TEMPLATE_CONFIG);
        if (configured == null || configured.trim().isEmpty()) configured = Constants.WORKING_DIR + "/templates/user-request-status.md";
        return Paths.get(configured);
    }

    private static Path localizedPath(Path base, String language) {
        String name = base.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : ".md";
        return base.resolveSibling(stem + "." + safeLanguage(language) + extension);
    }

    private static Path localizedPropertiesPath(Path base, String language) {
        String name = base.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        return base.resolveSibling(stem + "." + safeLanguage(language) + ".properties");
    }

    private static Path siblingProperties(Path base) {
        String name = base.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return base.resolveSibling((dot > 0 ? name.substring(0, dot) : name) + ".properties");
    }

    private static String safeLanguage(String language) {
        return language != null && language.matches("[A-Za-z0-9_-]+") ? language : "cs";
    }

    private static String resource(String name) {
        try (InputStream input = UserRequestStatusPageHtml.class.getResourceAsStream(name)) {
            if (input == null) return "";
            return new String(readAll(input), StandardCharsets.UTF_8);
        } catch (IOException e) { return ""; }
    }

    private static Properties loadProperties(String resource) {
        Properties properties = new Properties();
        try (InputStream input = UserRequestStatusPageHtml.class.getResourceAsStream(resource)) {
            if (input != null) properties.load(new java.io.InputStreamReader(input, StandardCharsets.UTF_8));
        } catch (IOException ignored) { }
        return properties;
    }

    private static void readProperties(Path path, Properties properties) {
        try (java.io.Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) { properties.load(reader); } catch (IOException ignored) { }
    }

    private static String read(Path path) {
        try { return new String(Files.readAllBytes(path), StandardCharsets.UTF_8); } catch (IOException e) { return ""; }
    }

    private static byte[] readAll(InputStream input) throws IOException {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[4096]; int read;
        while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
        return output.toByteArray();
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
}
