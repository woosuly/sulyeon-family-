// ═══════════════════════════════════════════════════════════
// 💬 카톡·문자 "읽어드릴까요?" 팝업 (안드로이드 앱, 받는 카톡방 + 연락처에 저장된 사람의 문자)
//   설연이 열려 있을 때 카톡이 오면: 팝업 + "카톡이 왔습니다. 읽어드릴까요?" 묻고 5초 듣기
//     "네·응·읽어" → 읽어 줌 / "아니·됐어" → 닫기 / 버튼으로도 가능
//   설연이 닫혀 있으면: 안드로이드 팝업 알림의 [읽어주기] 버튼 (KakaoAsk.java)
//   기본: 블루투스(차·이어폰) 연결됐을 때만. 앱 밖이면 블루투스로 "○○님 카톡이 왔습니다. 읽어드릴까요?"까지 들려 줌
//   설정 → 문자·카톡에서 끄기·조건 변경
// ═══════════════════════════════════════════════════════════
const kkN = () => window.Capacitor && Capacitor.Plugins && Capacitor.Plugins.SeolyeonNative;
let kkRec = null;
function kkPopup(room, from, text, n) {
    let m = document.getElementById('kk-pop');
    if (!m) { m = document.createElement('div'); m.id = 'kk-pop'; m.className = 'kk-pop'; document.body.appendChild(m); }
    const same = m.dataset.room === room && m.style.display === 'flex';
    m.dataset.room = room; m.style.display = 'flex';
    const sms = room.startsWith('문자 · '), what = sms ? '문자' : '카톡'; m.dataset.what = what;
    m.innerHTML = `<div class="kk-card${sms ? ' sms' : ''}"><div class="kk-h">${sms ? '✉️' : '💬'} <b>${famEsc(room)}</b>${n > 1 ? ` <em>${n}개</em>` : ''}</div>
        <div class="kk-t">${room === from || sms ? '' : famEsc(from) + ': '}${famEsc(String(text).slice(0, 80))}${String(text).length > 80 ? '…' : ''}</div>
        <div class="kk-q">${what}가 왔습니다. 읽어드릴까요? <span id="kk-mic" class="kk-mic"></span></div>
        <div class="kk-list" id="kk-list" style="display:none"></div>
        <div class="kk-b"><button class="fam-btn" onclick="kkNo()">괜찮아요</button><button class="fam-btn" onclick="kkView()">보기</button><button class="fam-btn" onclick="kkOpenApp()">${sms ? '문자' : '카톡'} 열기</button><button class="fam-btn pri" onclick="kkYes()">읽어주기</button></div></div>`;
    clearTimeout(kkPopup._t); kkPopup._t = setTimeout(() => kkHide(), 30000);
    if (!same) kkAskVoice();
}
// 보기: 쌓인 메시지 전부 펼침 (팝업은 닫히지 않게 시간 연장, 묻는 소리·듣기는 멈춤)
async function kkView() {
    const m = document.getElementById('kk-pop'), room = m && m.dataset.room, el = document.getElementById('kk-list'), N = kkN(); if (!room || !el) return;
    try { kkRec && kkRec.abort(); } catch (e) {} try { window.speechSynthesis && speechSynthesis.cancel(); } catch (e) {}
    const r = N && N.kakaoAsk ? await N.kakaoAsk({ room }).catch(() => ({})) : {}, list = r.list || [];
    const sms = room.startsWith('문자 · ');
    el.innerHTML = list.length ? list.map(x => `<div>${x.from && x.from !== room && !sms ? `<b>${famEsc(x.from)}</b> ` : ''}${famEsc(x.text)}</div>`).join('') : '<div style="color:#94a3b8">이미 읽었거나 지운 메시지입니다.</div>';
    el.style.display = 'block'; m.querySelector('.kk-t').style.display = 'none';
    clearTimeout(kkPopup._t); kkPopup._t = setTimeout(() => kkHide(), 120000);
}
// 원래 앱(카톡·문자)으로 가서 보기·답장
function kkOpenApp() {
    const m = document.getElementById('kk-pop'), sms = m && m.dataset.room && m.dataset.room.startsWith('문자 · '), N = kkN(); kkNo();
    if (N && N.openApp) N.openApp({ pkg: sms ? 'com.samsung.android.messaging' : 'com.kakao.talk' }).catch(() => {});
}
function kkHide() { const m = document.getElementById('kk-pop'); if (m) m.style.display = 'none'; try { kkRec && kkRec.abort(); } catch (e) {} kkRec = null; }
function kkYes() { const m = document.getElementById('kk-pop'), room = m && m.dataset.room; kkHide(); const N = kkN(); if (room && N && N.kakaoRead) N.kakaoRead({ room }); }
function kkNo() { const m = document.getElementById('kk-pop'), room = m && m.dataset.room; kkHide(); const N = kkN(); if (room && N && N.kakaoClear) N.kakaoClear({ room }); }
// 소리로 묻고 대답 듣기 (다른 걸 읽어 주는 중이거나 마이크 사용 중이면 버튼만)
function kkAskVoice() {
    const SR = window.SpeechRecognition || window.webkitSpeechRecognition, ss = window.speechSynthesis;
    if (!SR || !ss || ss.speaking || (typeof famRec !== 'undefined' && famRec)) return;
    const u = new SpeechSynthesisUtterance((document.getElementById('kk-pop')?.dataset.what || '카톡') + '가 왔습니다. 읽어드릴까요?'); u.lang = 'ko-KR';
    u.onend = () => {
        if (document.getElementById('kk-pop')?.style.display !== 'flex') return;
        const r = new SR(); kkRec = r; r.lang = 'ko-KR'; r.interimResults = false;
        const mic = document.getElementById('kk-mic'); if (mic) mic.textContent = '🎤 듣는 중';
        let said = '';
        r.onresult = e => { said = e.results[0][0].transcript || ''; };
        r.onend = () => {
            kkRec = null; const mc = document.getElementById('kk-mic'); if (mc) mc.textContent = '';
            if (/(네|예|응|어|읽어|그래|좋아|부탁)/.test(said) && !/(아니|싫|됐어|괜찮|나중)/.test(said)) kkYes();
            else if (/(아니|싫|됐어|괜찮|나중|그만)/.test(said)) kkNo();
        };
        r.onerror = () => {};
        try { r.start(); setTimeout(() => { try { r.stop(); } catch (e) {} }, 6000); } catch (e) { kkRec = null; }
    };
    ss.speak(u);
}
// 설정 → 문자·카톡
function kkSetHtml() {
    const N = kkN(); if (!N || !N.kakaoAsk) return '';
    setTimeout(() => N.kakaoAsk({}).then(r => { const c = document.getElementById('kk-on'), b = document.getElementById('kk-bt'); if (c) c.checked = !!r.on; if (b) b.checked = r.btOnly !== false; }).catch(() => {}), 50);
    return `<label class="fs-tog"><div><b>"읽어드릴까요?" 묻기</b><small>받는 카톡방 · 연락처에 있는 사람의 문자</small></div><input type="checkbox" id="kk-on" onchange="kkN().kakaoAsk({on:this.checked});famToast(this.checked?'읽어드릴지 묻습니다':'묻지 않습니다')"></label>
        <label class="fs-tog sub"><div><b>차·이어폰(블루투스) 연결됐을 때만</b></div><input type="checkbox" id="kk-bt" onchange="kkN().kakaoAsk({btOnly:this.checked})"></label>${nrSetHtml()}`;
}
// 뉴스 브리핑 자동 공유: 카톡으로 매일 오는 '주요신문 헤드라인'에 청주 날씨를 붙여 지정 방으로 (NewsRelay.java)
function nrSetHtml() {
    const N = kkN(); if (!N || !N.newsRelay) return '';
    setTimeout(nrLoad, 60);
    return `<label class="fs-tog"><div><b>뉴스 브리핑 자동 공유</b><small>카톡으로 오는 '주요신문 헤드라인'에 청주 날씨를 붙여 보냄 · 평일 아침 8시 · 주말·공휴일 제외</small></div><input type="checkbox" id="nr-on" onchange="nrSave({on:this.checked})"></label>
        <div class="fs-row sub"><div><b>보낼 방</b><small id="nr-log">불러오는 중…</small></div><input id="nr-room" class="fam-in" style="max-width:140px" onchange="nrSave({room:this.value})"></div>
        <div class="fs-row sub"><div><small>그 방 알림이 하루 안에 한 번은 와 있어야 보낼 수 있음 · 없으면 8시 이후 그 방에 새 알림이 올 때 보냄(21시까지)</small></div><button class="fam-btn" onclick="nrSave({send:true})">지금 보내기</button></div>
        <div class="fs-row sub"><textarea id="nr-paste" class="fam-in" rows="2" placeholder="시험: 뉴스 글을 붙여 넣고 →" style="flex:1"></textarea><button class="fam-btn pri" onclick="nrPaste()">붙여 보내기</button></div>`;
}
function nrShow(r) {
    const on = document.getElementById('nr-on'), rm = document.getElementById('nr-room'), lg = document.getElementById('nr-log');
    if (on) on.checked = !!r.on; if (rm && document.activeElement !== rm) rm.value = r.room || '';
    if (lg) lg.textContent = (r.log || '아직 받은 브리핑 없음') + (r.pend ? ' · 보낼 것 대기 중' : '');
}
function nrLoad() { const N = kkN(); if (N && N.newsRelay) N.newsRelay({}).then(nrShow).catch(() => {}); }
async function nrPaste() {
    const el = document.getElementById('nr-paste'); let t = (el && el.value || '').trim();
    if (!t) { try { t = (await navigator.clipboard.readText() || '').trim(); } catch (e) {} }
    if (t.length < 100) { famToast('뉴스 글을 붙여 넣어 주세요'); return; }
    famToast('날씨 붙여 보내는 중…'); await nrSave({ text: t }); if (el) el.value = '';
}
async function nrSave(o) {
    const N = kkN(); if (!N || !N.newsRelay) return;
    try { const r = await N.newsRelay(o); nrShow(r); if (o.text) famToast(r.pend ? '아직 못 보냄 — 그 방에 새 카톡이 오면 바로 보냅니다' : r.room + '에 보냈습니다'); else if (o.send) famToast(r.pend ? '아직 못 보냄 · 기록 확인' : (r.log || '보낼 브리핑이 없습니다')); else if ('on' in o) famToast(o.on ? '뉴스 브리핑을 ' + r.room + '에 공유합니다' : '자동 공유를 껐습니다'); }
    catch (e) { famToast('설정 실패: ' + e.message); }
}
(function () {
    const wait = () => { const N = kkN(); if (N && N.addListener) { try { N.addListener('kakaoIn', d => kkPopup(d.room, d.from, d.text, d.n)); } catch (e) {} } };
    window.addEventListener('load', () => setTimeout(wait, 800));
})();

// 한미연 폰: 카톡·문자가 원래 알림과 설연 팝업으로 두 번 오는 게 불편 → 처음 한 번 '읽어드릴까요?'와 카톡 받을 방을 꺼 둠 (설정 → 문자·카톡에서 다시 켤 수 있음)
function kkWifeOff() {
    const N = kkN(); if (!N || !N.kakaoAsk || typeof famUser !== 'function' || famUser() !== '한미연') return false;
    try { if (localStorage.getItem('kkWifeOff1')) return false; } catch (e) { return false; }
    N.kakaoAsk({ on: false }).catch(() => {});
    if (N.setKakaoRooms) N.setKakaoRooms({ rooms: [] }).catch(() => {});
    try { localStorage.setItem('kkWifeOff1', '1'); } catch (e) {}
    return true;
}
// 정우설 폰: 처음 한 번 뉴스 브리핑 자동 공유를 'SDI 전우회'로 켜 둠
function nrFirstOn() {
    const N = kkN(); if (!N || !N.newsRelay || typeof famUser !== 'function' || famUser() !== '정우설') return false;
    try { if (localStorage.getItem('nrOn1')) return false; localStorage.setItem('nrOn1', '1'); } catch (e) { return false; }
    N.newsRelay({ on: true, room: 'SDI 전우회' }).catch(() => {});
    return true;
}
// 앞으로 1년 공휴일(대체·임시·선거일 포함)을 폰에 넘겨 둠 → 그날은 뉴스 브리핑을 보내지 않음
function nrHoliList() {
    if (typeof famHoli !== 'function' || typeof famDs !== 'function') return '';
    const out = [], d = new Date(); d.setHours(12, 0, 0, 0);
    for (let i = 0; i < 400; i++, d.setDate(d.getDate() + 1)) { const ds = famDs(d); if (famHoli(ds)) out.push(ds); }
    return out.join(',');
}
function nrHoliSync() { const N = kkN(); if (!N || !N.newsRelay) return; const h = nrHoliList(); if (h) N.newsRelay({ holi: h }).catch(() => {}); }
(() => { const wait = () => { if (window.firebase && firebase.auth) firebase.auth().onAuthStateChanged(u => { if (u) setTimeout(() => { kkWifeOff(); nrFirstOn(); setTimeout(nrHoliSync, 3000); }, 2000); }); else setTimeout(wait, 1000); }; wait(); })();
