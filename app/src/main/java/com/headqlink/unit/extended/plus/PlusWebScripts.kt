package com.headqlink.unit.extended.plus

/**
 * Scripts the browser injects into pages (from Qonecta 0.1.6, `AdBlockJs` and `YouTubeQuality`):
 * - [ADBLOCK_JS]: hides ad slots and, on YouTube, strips the ads out of the player response and
 *   skips/mutes any ad that still plays (blocking domains alone cannot, since YouTube serves its ads
 *   from its own servers).
 * - [youtubeQualityJs]: caps YouTube's quality (0 = Auto, 360, 480, 720) to spare the car's data.
 */
object PlusWebScripts {

    private const val GENERIC_AD_CSS =
        "ins.adsbygoogle,.adsbygoogle,[id^=\"google_ads_iframe\"],[id^=\"div-gpt-ad\"],[data-google-query-id]," +
            "iframe[src*=\"doubleclick.net\"],iframe[src*=\"googlesyndication.com\"],[id^=\"taboola-\"]," +
            ".trc_related_container,.OUTBRAIN,.ob-widget{display:none!important}"

    private const val YOUTUBE_AD_CSS =
        "ytm-promoted-sparkles-web-renderer,ytm-promoted-video-renderer,ytm-companion-ad-renderer,ytm-ad-slot-renderer," +
            "ad-slot-renderer,ytd-ad-slot-renderer,ytd-promoted-sparkles-web-renderer,ytd-promoted-video-renderer," +
            "ytd-display-ad-renderer,ytd-in-feed-ad-layout-renderer,ytd-banner-promo-renderer,ytm-statement-banner-renderer," +
            "ytd-statement-banner-renderer,ytm-paid-content-overlay-renderer,#player-ads,#masthead-ad," +
            ".ytp-ad-overlay-container,.ytp-ad-image-overlay,.ytp-ad-text-overlay{display:none!important}"

    private fun jsQuoted(s: String): String = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    /** Ad blocking for any page, plus YouTube ad pruning, skipping and muting. */
    val ADBLOCK_JS: String = "(function(){" +
        "if(window.__hqlAd)return;window.__hqlAd=1;" +
        "var yt=/(^|\\.)youtube(-nocookie)?\\.com$/.test(location.hostname);" +
        "var css=" + jsQuoted(GENERIC_AD_CSS) + "+(yt?" + jsQuoted(YOUTUBE_AD_CSS) + ":'');" +
        "function addCss(){try{var s=document.createElement('style');s.textContent=css;" +
        "(document.head||document.documentElement).appendChild(s);}catch(e){}}" +
        "if(document.documentElement)addCss();else document.addEventListener('DOMContentLoaded',addCss);" +
        "if(!yt)return;" +
        "var K=['adPlacements','playerAds','adSlots','adBreakHeartbeatParams'];" +
        "function clean(o){if(!o||typeof o!=='object')return;for(var i=0;i<K.length;i++){if(K[i] in o)try{delete o[K[i]];}catch(e){}}}" +
        "function prune(o){try{if(Array.isArray(o)){for(var j=0;j<o.length;j++){clean(o[j]);if(o[j])clean(o[j].playerResponse);}}" +
        "else if(o&&typeof o==='object'){clean(o);clean(o.playerResponse);}}catch(e){}return o;}" +
        "var P=JSON.parse;JSON.parse=function(){return prune(P.apply(this,arguments));};" +
        "if(window.Response&&Response.prototype.json){var J=Response.prototype.json;" +
        "Response.prototype.json=function(){return J.apply(this,arguments).then(prune);};}" +
        "try{var ip;Object.defineProperty(window,'ytInitialPlayerResponse',{configurable:true," +
        "get:function(){return ip;},set:function(v){ip=prune(v);}});}catch(e){}" +
        "var muted=false;" +
        "setInterval(function(){try{" +
        "var ad=document.querySelector('.ad-showing,.ad-interrupting');var v=document.querySelector('video');" +
        "if(ad&&v){if(!muted){muted=true;v.muted=true;}" +
        "if(isFinite(v.duration)&&v.duration>0&&v.currentTime<v.duration-0.3)v.currentTime=v.duration-0.1;}" +
        "else if(muted&&v){muted=false;v.muted=false;}" +
        "var b=document.querySelector('.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button," +
        ".ytp-ad-skip-button-slot button,.ytp-ad-overlay-close-button');if(b)b.click();" +
        "}catch(e){}},400);" +
        "})();"

    /** Keeps YouTube at [q]p (0 = Auto, 360, 480, 720); re-applied every 2 s as the player changes. */
    fun youtubeQualityJs(q: Int): String {
        val safeQ = maxOf(0, q)
        return "(function(q){window.__hqlYtq=q;if(window.__hqlYtqT)return;" +
            "function lv(n){return n>=720?'hd720':n>=480?'large':n>=360?'medium':'small';}" +
            "function ap(){var t=window.__hqlYtq;if(!t)return;" +
            "try{var n=Date.now();localStorage.setItem('yt-player-quality',JSON.stringify({data:JSON.stringify(" +
            "{quality:t,previousQuality:t}),expiration:n+31536000000,creation:n}));}catch(e){}" +
            "var p=document.getElementById('movie_player')||document.querySelector('.html5-video-player');" +
            "if(!p||!p.setPlaybackQualityRange)return;var l=lv(t);" +
            "try{if(p.getPlaybackQuality&&p.getPlaybackQuality()==l)return;p.setPlaybackQualityRange(l,l);" +
            "if(p.setPlaybackQuality)p.setPlaybackQuality(l);}catch(e){}}" +
            "window.__hqlYtqT=setInterval(ap,2000);ap();})($safeQ)"
    }
}
