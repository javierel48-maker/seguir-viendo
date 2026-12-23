package com.seguirviendo
import android.net.Uri

// Utilidades del navegador propio: direcciones permitidas y bloqueo de anuncios, rastreadores y ventanas de publicidad.
object WebUtil {
    fun strip(h: String): String = h.lowercase().removePrefix("www.")
    fun host(url: String): String = strip(try { Uri.parse(url).host ?: "" } catch (e: Exception) { "" })
    // v50: dirección para mostrar en las listas: dominio + ruta (ej. ok.ru/video), sin https:// ni la barra final.
    fun show(url: String): String = try {
        val u = Uri.parse(url); val pth = (u.path ?: "").trimEnd('/')
        host(url) + pth
    } catch (e: Exception) { host(url) }

    // Arregla lo que escribas: agrega https:// y exige que tenga un punto (pagina.com).
    fun norm(raw: String): String? {
        var t = raw.trim().replace(" ", "")
        if (t.isEmpty()) return null
        if (t.startsWith("http://")) t = "https://" + t.substring(7)
        if (!t.startsWith("https://")) t = "https://$t"
        val h = try { Uri.parse(t).host } catch (e: Exception) { null } ?: return null
        if (!h.contains(".")) return null
        return t
    }
}

object AdBlock {
    // Dominios conocidos de publicidad, ventanas emergentes y rastreo. Se bloquean ellos y todos sus subdominios.
    private val hosts: Set<String> = hashSetOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com", "google-analytics.com",
        "googletagservices.com", "googletagmanager.com", "pagead2.googlesyndication.com", "adsense.com", "admob.com",
        "taboola.com", "outbrain.com", "mgid.com", "revcontent.com", "zemanta.com", "adblade.com", "content.ad",
        "popads.net", "popcash.net", "popcdn.net", "propellerads.com", "propellerclick.com", "exoclick.com", "exosrv.com",
        "adsterra.com", "adsterratools.com", "juicyads.com", "trafficjunky.com", "trafficfactory.biz", "adcash.com",
        "clickadu.com", "hilltopads.net", "hilltopads.com", "monetag.com", "a-ads.com", "ad-maven.com", "admaven.com",
        "richpush.co", "onclickads.net", "onclkds.com", "clickaine.com", "adspyglass.com", "adxpansion.com", "bidvertiser.com",
        "revenuehits.com", "plugrush.com", "evadav.com", "pushame.com", "push-sdk.com", "notifpush.com", "pushprofit.net",
        "adnxs.com", "rubiconproject.com", "pubmatic.com", "openx.net", "criteo.com", "criteo.net", "adform.net",
        "smartadserver.com", "amazon-adsystem.com", "moatads.com", "adsrvr.org", "casalemedia.com", "indexww.com",
        "scorecardresearch.com", "quantserve.com", "hotjar.com", "mouseflow.com", "statcounter.com", "histats.com",
        "yandex.ru", "mc.yandex.ru", "adriver.ru", "mail.ru", "top-fwz1.mail.ru", "mxptint.net", "ad.gt", "adtng.com",
        "adtelligent.com", "advertising.com", "advertserve.com", "adsco.re", "adskeeper.com", "adscale.de", "adtech.de",
        "lijit.com", "sharethrough.com", "teads.tv", "teads.com", "spotxchange.com", "springserve.com", "yieldmo.com",
        "tsyndicate.com", "tubecorporate.com", "realsrv.com", "voluumtrk.com", "voluum.com", "adk2x.com", "bongacams.com",
        "dtscout.com", "dtscdn.com", "ero-advertising.com", "creative-serving.com", "syndication.exdynsrv.com", "kerg.net",
        "wpadmngr.com", "wpushorg.com", "ofcdn.com", "bestcontentweb.top", "betterstat.com", "cdn4ads.com", "clksite.com",
        "go.oclasrv.com", "oclasrv.com", "ad-delivery.net", "ad.doubleclick.net", "popunder.net", "pop-under.com",
        "aqml.org", "bancadeltempoidea.org", "directyp.org", "show-creative1.com", "show-sb.com",
        "storageimagedisplay.com", "cloudpiko.com", "apptracer.ru", "cloudflareinsights.com",
        "trackingclick.net", "clickfuse.com", "linkbucks.com", "adf.ly", "shorte.st", "bc.vc", "ouo.io",
        // v32: Shein (cartel de cupones dentro del reproductor), rastreo y anuncios vistos en "Dominios"
        "shein.com", "sheingsp.com", "ltwebstatic.com", "dotfashion.cn", "shop-mora.com", "tiktokcdn.com", "apitd.net",
        "srmdata-us.com", "facebook.net", "facebook.com", "ecs.us-west-2.on.aws",
        "405kk.com", "484r.com", "audinifer.com", "bblaa.com", "huntrexus.com", "inkvm.com", "arctiumplunger.com",
        "llvpn.com", "luugy.com",
        // v34: cartel flotante de ELTIOPELIS en animados y servidores de nombres raros
        "mosevura.com", "beraymoonway.com", "ecommercesolution.sbs", "fernflavius.cyou"
    )

    // Partes de la dirección que casi siempre son publicidad.
    private val words = listOf("/popunder", "/pop-under", "/popads", "/adserver", "/pagead/", "/banner_ads", "/ads/banner", "/advert/", "ad_frame", "/prebid")

    fun blocked(u: Uri): Boolean {
        val host = (u.host ?: return false).lowercase()
        var h = host
        while (true) {
            if (hosts.contains(h)) return true
            val i = h.indexOf('.')
            if (i < 0) break
            h = h.substring(i + 1)
            if (!h.contains('.')) break
        }
        if (host.endsWith(".cfd") || host.endsWith(".rest") || host.endsWith(".sbs") || host.endsWith(".cyou")) return true   // terminaciones que casi solo usa la publicidad
        if (host.startsWith("ads.") || host.startsWith("adserver.") || host.startsWith("tracking.") || host.startsWith("popunder.")) return true
        val path = (u.path ?: "").lowercase()
        return words.any { path.contains(it) }
    }

    // Esconde los huecos de publicidad más comunes dentro de la página y anula las ventanas nuevas que no pediste con un toque
    // (las que sí pediste pasan al navegador, que solo deja abrir el reproductor ok.ru).
    const val CLEAN_JS = "(function(){try{var s=document.createElement('style');" +
        "s.textContent='ins.adsbygoogle,.adsbygoogle,[id^=\"google_ads\"],iframe[src*=\"doubleclick\"],iframe[src*=\"googlesyndication\"]," +
        "iframe[src*=\"adsterra\"],iframe[src*=\"exoclick\"],[id^=\"div-gpt-ad\"],.ad-banner,.ads-banner,.popup-ad,img[src*=\"eltiopelis\" i],img[alt*=\"tiopelis\" i],a[href*=\"eltiopelis\" i]{display:none!important}';" +
        "document.documentElement.appendChild(s);var o=window.open;window.open=function(){try{if(navigator.userActivation&&navigator.userActivation.isActive)return o.apply(window,arguments);}catch(e){}return null};}catch(e){}})();"

    // Intenta pasar a pantalla completa los videos de la página apenas empiezan (solo si el navegador lo permite).
    const val FS_JS = "(function(){if(window.__svfs)return;window.__svfs=1;document.addEventListener('play',function(e){" +
        "try{var v=e.target;if(v&&v.requestFullscreen&&!document.fullscreenElement){v.requestFullscreen().catch(function(){});}}catch(x){}},true);})();"

    // Esconde carteles chicos: imágenes con enlace a OTRO sitio que flotan (posición fija/absoluta/sticky) sobre la página.
    val BANNER_JS = """
(function(){var n=0,PH=location.hostname,OK=/ok\.ru|okcdn|trakt|themoviedb|imdb|youtube|google|facebook\.com\/sharer/i;
document.querySelectorAll('a[href]').forEach(function(a){try{var h=a.hostname;if(!h||h===PH||OK.test(a.href))return;var im=a.querySelector('img');if(!im)return;
var r=a.getBoundingClientRect();if(r.width<40||r.height<16||r.width*r.height>innerWidth*innerHeight*0.2)return;
var e=a,fl=false;for(var i=0;i<5&&e&&e!==document.body;i++){var p=getComputedStyle(e).position;if(p==='fixed'||p==='absolute'||p==='sticky'){fl=true;break;}e=e.parentElement;}
if(fl){(e||a).style.setProperty('display','none','important');n++;}}catch(x){}});
return n;})()
"""

    // Marca los capítulos vistos en una lista (los apaga y les pone una tilde) y se desplaza al siguiente sin ver.
    // Devuelve "x,y" del siguiente (en píxeles de la página) o "".
    val MARK_JS = """
(function(W){
function key(a){try{var u=new URL(a.getAttribute('href'),location.href);var h=u.hostname.replace(/^www\./,'');
var m=u.pathname.match(/\/video(?:embed)?\/(\d+)/);if(/(^|\.)ok\.ru$/.test(h)&&m)return 'ok:'+m[1];
return h+u.pathname.replace(/\/+$/,'').toLowerCase();}catch(e){return '';}}
function shape(k){if(k.indexOf('ok:')===0)return 'ok';var i=k.indexOf('/');var h=k.slice(0,i),p=k.slice(i+1).split('/');return h+'/'+p[0]+'#'+p.length;}
var set={},sh={};W.forEach(function(k){set[k]=1;sh[shape(k)]=1;});
var as=document.querySelectorAll('a[href]'),cand=[],idx={},lastW=-1;
for(var i=0;i<as.length;i++){var a=as[i],k=key(a);if(!k)continue;
if(!set[k]&&a.getAttribute('data-svw')){a.style.removeProperty('opacity');var bb=a.querySelector('b[data-svb]');if(bb)bb.remove();a.removeAttribute('data-svw');}
if(!sh[shape(k)])continue;
if(set[k]){a.style.setProperty('opacity','0.4','important');if(!a.getAttribute('data-svw')){a.setAttribute('data-svw','1');a.insertAdjacentHTML('afterbegin','<b data-svb="1" style="color:#3f3;background:#000;padding:0 4px;margin-right:4px;border-radius:3px">\u2713</b>');}}
if(idx[k]===undefined){idx[k]=cand.length;cand.push({a:a,k:k});if(set[k])lastW=cand.length-1;}}
if(!cand.length)return '';
var t=null;for(var j=lastW+1;j<cand.length;j++){if(!set[cand[j].k]){t=cand[j];break;}}
if(!t)for(var j=0;j<cand.length;j++){if(!set[cand[j].k]){t=cand[j];break;}}
if(!t)return '';
t.a.scrollIntoView({block:'center'});var r=t.a.getBoundingClientRect();
return Math.round(r.left+r.width/2)+','+Math.round(r.top+r.height/2);})(__W__)
"""

    // Saca el silencio de los videos (ok.ru arranca mudo).
    const val UNMUTE_JS = "(function(){try{document.querySelectorAll('video').forEach(function(v){try{if(v.muted)v.muted=false;if(v.volume===0)v.volume=1;}catch(e){}});}catch(e){}})();"

    // ¿Hay un reproductor en la página? (para guardar el capítulo donde estás)
    const val PLAYER_JS = "(function(){return !!document.querySelector('video,iframe[src*=\"embed\"],iframe[src*=\"player\"],iframe[src*=\"ok.ru\"],iframe[src*=\"earnvids\"],iframe[src*=\"streamhg\"],iframe[src*=\"video\"]');})()"

    // Pausa o reanuda el video (si está en esta misma página). Devuelve 1 si lo encontró.
    const val PAUSE_JS = "(function(){var v=document.querySelector('video');if(!v)return 0;try{if(v.paused)v.play();else v.pause();}catch(e){return 0;}return 1;})()"

    // Capítulo siguiente (dir=1) o anterior (dir=-1). Prefiere los botones propios del sitio ("SIGUIENTE" / "ANTERIOR").
    // Devuelve "H:<enlace>" (la app decide si es de la misma serie), "C" (hizo clic en un botón) o "0".
    private const val NAV_JS = """
(function(d){var SEP='[\\s\\u2190\\u2192\\u00ab\\u00bb\\u2039\\u203a\\u25c0\\u25b6\\u25ba\\u25c4>\\-]*';
var W=d>0?'(siguiente|next|sig\\.?)':'(anterior|previous|prev\\.?|ant\\.?)';
var ex=new RegExp('^'+SEP+W+'(\\s*(cap[i\\u00ed]tulo|episodio|ep\\.?))?'+SEP+'$','i');
var re=d>0?/siguiente|next/i:/anterior|previous|prev/i;
var els=document.querySelectorAll('a[href],button'),best=null,sc=0;
for(var i=0;i<els.length;i++){var e=els[i];if(e.offsetParent===null)continue;
var t=((e.innerText||'')+'').replace(/\s+/g,' ').trim();var s=0;
if(t.length<=30&&ex.test(t))s=10;
else{var rel=(e.getAttribute('rel')||'').toLowerCase();
if(rel.indexOf(d>0?'next':'prev')>=0)s=5;
else if(t.length<=40&&re.test(t)&&/cap|epis/i.test(t))s=4;}
if(s>sc){sc=s;best=e;}}
if(!best||sc<4)return '0';
var h=best.getAttribute('href');
if(best.tagName==='A'&&h&&h!=='#'&&h.indexOf('javascript')!==0)return 'H:'+best.href;
best.click();return 'C';})(__D__)
"""
    fun navJs(dir: Int) = NAV_JS.replace("__D__", dir.toString())
    // Igual, pero sin hacer clic: solo devuelve el enlace del capítulo (o "0").
    fun navJsDry(dir: Int) = navJs(dir).replace("best.click();return 'C';", "return '0';")

    // Marcos (iframes) de la página: para saber por qué un reproductor queda en negro.
    const val FRAMES_JS = "(function(){var o=[];document.querySelectorAll('iframe').forEach(function(f){var r=f.getBoundingClientRect(),cs=getComputedStyle(f);var hid=cs.display==='none'||cs.visibility==='hidden'||r.width<2;o.push((f.src||f.getAttribute('data-src')||'(sin direccion)').slice(0,70)+' ['+Math.round(r.width)+'x'+Math.round(r.height)+(hid?' OCULTO':'')+']');});return o.join('\\n');})()"

    // Oculta las capas que quedan fijas (o flotando con z-index alto) sobre la página: carteles de publicidad.
    // Busca en todo el documento (también fuera del body), mira los hijos y el shadow DOM de contenedores sin tamaño,
    // y no toca nada que tenga adentro un video o el reproductor (ok.ru).
    val CLEAN_OVERLAYS_JS = """
(function(){var n=0,W=innerWidth,H=innerHeight,A=W*H;
function keep(e){try{if(e.closest&&e.closest('.jwplayer,[class*="jw-"],.plyr,.video-js,.vjs-menu'))return true;}catch(x){}return e.tagName==='VIDEO'||e.hasAttribute('data-svmax')||e.hasAttribute('data-svsv')||!!e.querySelector('video,[data-svmax],iframe[src*="ok.ru"],iframe[src*="okcdn"]')||(e.tagName==='IFRAME'&&/ok\.ru|okcdn|streamhg|hglink/i.test(e.src||''));}
function area(e){var r=e.getBoundingClientRect();var a=r.width*r.height;var k=e.children;for(var i=0;i<k.length;i++){var q=k[i].getBoundingClientRect();a=Math.max(a,q.width*q.height);}
if(e.shadowRoot){e.shadowRoot.querySelectorAll('*').forEach(function(s){var q=s.getBoundingClientRect();a=Math.max(a,q.width*q.height);});}return a;}
var AD=/shein|shop-mora|ltwebstatic|tiktok|doubleclick|googlesyndication|adsterra|exoclick|\.cfd|\.rest|popads|propeller/i;
document.querySelectorAll('iframe').forEach(function(f){try{var s=f.src||'';if(AD.test(s)&&!/ok\.ru|okcdn|streamhg|hglink/i.test(s)){f.style.setProperty('display','none','important');n++;}}catch(x){}});
document.documentElement.querySelectorAll('*').forEach(function(e){try{
var t=e.tagName;if(t==='HTML'||t==='BODY'||t==='HEAD'||t==='SCRIPT'||t==='STYLE'||t==='LINK'||t==='META')return;
var cs=getComputedStyle(e);if(cs.display==='none'||cs.visibility==='hidden')return;
var fx=cs.position==='fixed',ab=cs.position==='absolute'&&(parseInt(cs.zIndex)||0)>=1000;
if(!fx&&!ab)return;if(keep(e))return;
if(area(e)<A*(fx?0.02:0.2))return;
e.style.setProperty('display','none','important');n++;}catch(x){}});
return n;})()
"""

    // Vigila la página: lo que se agrega DESPUÉS de cargar y queda flotando grande encima (cartel de publicidad) se esconde solo.
    const val OBS_JS = "(function(){if(window.__svobs)return;window.__svobs=1;var q=[],t=null;" +
        "function keep(e){try{if(e.closest&&e.closest('.jwplayer,[class*=\"jw-\"],.plyr,.video-js,.vjs-menu'))return true;}catch(x){}return e.tagName==='VIDEO'||e.hasAttribute('data-svmax')||e.hasAttribute('data-svsv')||!!e.querySelector('video,[data-svmax],iframe[src*=\"ok.ru\"],iframe[src*=\"okcdn\"]')||(e.tagName==='IFRAME'&&/ok\\.ru|okcdn|streamhg|hglink/i.test(e.src||''));}" +
        "function chk(){t=null;var W=innerWidth,H=innerHeight;q.forEach(function(e){try{if(!e.isConnected)return;var cs=getComputedStyle(e);if(cs.display==='none')return;" +
        "var fx=cs.position==='fixed',ab=cs.position==='absolute'&&(parseInt(cs.zIndex)||0)>=1000;if(!fx&&!ab)return;if(keep(e))return;" +
        "var r=e.getBoundingClientRect();if(r.width*r.height<W*H*0.1)return;e.style.setProperty('display','none','important');}catch(x){}});q=[];}" +
        "new MutationObserver(function(ms){ms.forEach(function(m){m.addedNodes.forEach(function(n){if(n.nodeType===1)q.push(n);});});if(!t)t=setTimeout(chk,300);})" +
        ".observe(document.documentElement,{childList:true,subtree:true});})();"

    // Estira el video o reproductor (el iframe de ok.ru, etc.) a toda la pantalla; si ya está estirado, lo devuelve a su lugar.
    // Además neutraliza transform/overflow/filter/contain de todos sus contenedores (si no, el iframe queda recortado = pantalla negra)
    // y esconde los otros carteles fijos para que no tapen.
    val MAX_JS = """
(function(){
var S=document.querySelectorAll('[data-svsv]');
if(S.length){S.forEach(function(x){var v=x.getAttribute('data-svsv');if(v==='~')x.removeAttribute('style');else x.setAttribute('style',v);x.removeAttribute('data-svsv');});
document.querySelectorAll('[data-svmax]').forEach(function(x){x.removeAttribute('data-svmax');});
document.querySelectorAll('[data-svhide]').forEach(function(x){x.style.removeProperty('display');x.removeAttribute('data-svhide');});
document.documentElement.style.overflow=window.__svov||'';return 'off';}
function pick(min,sel){return [].slice.call(document.querySelectorAll(sel)).map(function(e){var r=e.getBoundingClientRect();var s=(e.src||e.getAttribute('src')||'');
var p=(e.tagName==='VIDEO'||/ok\.ru|okcdn|embed|player|video|stream|vid/i.test(s))?1:0;return {e:e,a:r.width*r.height,p:p};})
.filter(function(o){return o.a>min;}).sort(function(x,y){return y.p-x.p||y.a-x.a;})}
var c=pick(20000,'video,iframe');if(!c.length)c=pick(2500,'video,iframe');if(!c.length)c=pick(2500,'[class*=player],[id*=player],[class*=Player]');
if(!c.length)return 'none';
var e=c[0].e;
function sv(x){if(!x.hasAttribute('data-svsv'))x.setAttribute('data-svsv',x.getAttribute('style')||'~');}
sv(e);e.setAttribute('data-svmax','1');
for(var a=e.parentElement;a;a=a.parentElement){sv(a);var st=a.style;
['transform','filter','backdrop-filter','contain','clip-path','perspective','mask','mix-blend-mode'].forEach(function(k){st.setProperty(k,'none','important');});
st.setProperty('overflow','visible','important');st.setProperty('opacity','1','important');
if(a!==document.documentElement&&getComputedStyle(a).position!=='static')st.setProperty('z-index','2147483647','important');}
document.querySelectorAll('*').forEach(function(x){try{var t=x.tagName;if(t==='HTML'||t==='BODY'||t==='HEAD'||t==='SCRIPT'||t==='STYLE'||x===e||x.contains(e)||e.contains(x))return;
var cs=getComputedStyle(x);if(cs.display==='none')return;var fx=cs.position==='fixed',ab=cs.position==='absolute'&&(parseInt(cs.zIndex)||0)>=1000;if(!fx&&!ab)return;
x.setAttribute('data-svhide','1');x.style.setProperty('display','none','important');}catch(q){}});
e.style.cssText='position:fixed!important;left:0!important;top:0!important;width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;min-width:0!important;min-height:0!important;z-index:2147483647!important;background:#000!important;border:0!important;margin:0!important;padding:0!important;transform:none!important;display:block!important;visibility:visible!important;opacity:1!important';
window.__svov=document.documentElement.style.overflow;document.documentElement.style.overflow='hidden';
return 'on';})()
"""
}
