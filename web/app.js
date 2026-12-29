let session = { server: 'srv1', dns: '', username: '', password: '', info: {} };
let homeType = 'vod', homeItems = [], liveChannels = [], dramaItems = [], hls = null, heroIdx = 0;
let selectedHomeCategoryId = null, heroSlides = [], heroPointerStart = null, heroPaused = false;
const savedAccountsStorageKey = 'iptv_saved_accounts';
let savedAccounts = [];

class LoginValidationError extends Error {
    constructor(code) {
        super(code);
        this.code = code;
    }
}

const tabCache = {
    vodCategories: null,
    seriesCategories: null,
    vodItemsByCategory: new Map(),
    seriesItemsByCategory: new Map(),
    liveCategories: null,
    liveItemsByCategory: new Map(),
    liveInitialized: false,
    sportsInitialized: false,
    dramaInitialized: false,
};
const apiResponseCache = new Map();

const platformBrands = [
    { name: "Netflix", tokens: ["netflix"], style: "bg-[#e50914] text-white" },
    { name: "Prime Video", tokens: ["prime video", "amazon prime", "primevideo"], style: "bg-[#0f79af] text-white" },
    { name: "Disney+", tokens: ["disney", "disney+"], style: "bg-[#102f91] text-white" },
    { name: "HBO Max", tokens: ["hbo", "hbo max", "max"], style: "bg-gradient-to-r from-[#4b1e99] to-[#7326e7] text-white" },
    { name: "Paramount+", tokens: ["paramount", "paramount+"], style: "bg-[#1046b9] text-white" },
    { name: "ViX", tokens: ["vix", "vix+"], style: "bg-gradient-to-r from-[#ff6b00] to-[#ff0a45] text-white" },
    { name: "Hulu", tokens: ["hulu"], style: "bg-[#1ce783] text-black" },
    { name: "Crunchyroll", tokens: ["crunchyroll"], style: "bg-[#f47521] text-white" },
    { name: "Apple TV+", tokens: ["apple tv", "apple tv+"], style: "bg-[#f5f5f7] text-black" },
];

window.addEventListener('DOMContentLoaded', () => {
    let s = null;
    try {
        s = JSON.parse(localStorage.getItem('iptv_creds') || 'null');
    } catch {
        localStorage.removeItem('iptv_creds');
    }
    const savedServer = localStorage.getItem('iptv_server') || s?.server;
    if (savedServer && document.querySelector(`#server option[value="${CSS.escape(savedServer)}"]`)) {
        document.getElementById('server').value = savedServer;
    }
    if (s) {
        document.getElementById('username').value = s.username || '';
        document.getElementById('password').value = s.password || '';
    }
    savedAccounts = loadSavedAccounts();
    renderSavedAccounts();
    initWebSettings();
});

function loadSavedAccounts() {
    try {
        const accounts = JSON.parse(localStorage.getItem(savedAccountsStorageKey) || '[]');
        return Array.isArray(accounts) ? accounts.filter(account =>
            account && typeof account.server === 'string'
            && typeof account.username === 'string' && account.username.trim()
            && typeof account.password === 'string'
        ) : [];
    } catch {
        return [];
    }
}

function persistSavedAccounts() {
    localStorage.setItem(savedAccountsStorageKey, JSON.stringify(savedAccounts));
}

function renderSavedAccounts() {
    const list = document.getElementById('saved-accounts-list');
    if (!list) return;
    list.replaceChildren();
    savedAccounts.forEach((account) => {
        const card = document.createElement('div');
        card.className = 'flex min-w-0 shrink-0 items-center rounded-xl border border-zinc-700 bg-[#1e1e1e] transition-colors hover:border-[#ff5500]';

        const select = document.createElement('button');
        select.type = 'button';
        select.className = 'min-w-0 px-3 py-2 text-left';
        select.setAttribute('aria-label', `Iniciar sesión como ${account.username}`);
        const user = document.createElement('span');
        user.className = 'block max-w-40 truncate text-xs font-bold text-white';
        user.textContent = account.username;
        const server = document.createElement('span');
        server.className = 'block max-w-40 truncate text-[10px] text-zinc-400';
        server.textContent = document.querySelector(`#server option[value="${CSS.escape(account.server)}"]`)?.textContent || account.server;
        select.append(user, server);
        select.addEventListener('click', () => {
            document.getElementById('server').value = account.server;
            localStorage.setItem('iptv_server', account.server);
            document.getElementById('username').value = account.username;
            document.getElementById('password').value = account.password;
            document.getElementById('login-form').requestSubmit();
        });

        const remove = document.createElement('button');
        remove.type = 'button';
        remove.className = 'px-3 py-3 text-zinc-400 transition-colors hover:text-red-400';
        remove.setAttribute('aria-label', `Eliminar cuenta ${account.username}`);
        remove.innerHTML = '<i class="fa-solid fa-xmark" aria-hidden="true"></i>';
        remove.addEventListener('click', () => {
            savedAccounts = savedAccounts.filter(item =>
                item.server !== account.server || item.username !== account.username
            );
            persistSavedAccounts();
            renderSavedAccounts();
        });

        card.append(select, remove);
        list.append(card);
    });

    const add = document.createElement('button');
    add.type = 'button';
    add.className = 'shrink-0 rounded-xl border border-dashed border-zinc-700 px-3 py-2 text-xs font-bold text-zinc-300 transition-colors hover:border-[#ff5500] hover:text-white';
    add.textContent = '+ Agregar cuenta';
    add.addEventListener('click', () => {
        document.getElementById('username').value = '';
        document.getElementById('password').value = '';
        document.getElementById('username').focus();
    });
    list.append(add);
}

function parseXtreamExpirationMillis(raw) {
    if (raw == null) return null;
    const value = String(raw).trim();
    if (!value || value.toLowerCase() === 'null') return null;
    if (/^-?\d+$/.test(value)) {
        const seconds = Number(value);
        if (!Number.isSafeInteger(seconds)) throw new LoginValidationError('invalid');
        if (seconds === 0) return null;
        const milliseconds = seconds * 1000;
        if (!Number.isSafeInteger(milliseconds) || !Number.isFinite(new Date(milliseconds).getTime())) {
            throw new LoginValidationError('invalid');
        }
        return milliseconds;
    }

    const slashDate = value.match(/^(\d{2})\/(\d{2})\/(\d{4})(?: (\d{2}):(\d{2}))?$/)
        || value.match(/^(\d{2})-(\d{2})-(\d{4}) (\d{2}):(\d{2})$/);
    if (slashDate) {
        const [, day, month, year, hour = '00', minute = '00'] = slashDate;
        const date = new Date(Number(year), Number(month) - 1, Number(day), Number(hour), Number(minute));
        if (date.getFullYear() !== Number(year) || date.getMonth() !== Number(month) - 1
            || date.getDate() !== Number(day) || date.getHours() !== Number(hour)
            || date.getMinutes() !== Number(minute)) throw new LoginValidationError('invalid');
        return date.getTime();
    }

    const isoDate = value.match(/^(\d{4})-(\d{2})-(\d{2})(?:[ T]\d{2}:\d{2}:\d{2}(?:\.\d{1,3})?(?:Z|[+-]\d{2}:\d{2})?)?$/);
    if (isoDate) {
        const date = new Date(0);
        date.setUTCFullYear(Number(isoDate[1]), Number(isoDate[2]) - 1, Number(isoDate[3]));
        if (date.getUTCFullYear() !== Number(isoDate[1])
            || date.getUTCMonth() !== Number(isoDate[2]) - 1
            || date.getUTCDate() !== Number(isoDate[3])) throw new LoginValidationError('invalid');
        const timestamp = Date.parse(value);
        if (Number.isFinite(timestamp)) return timestamp;
    }
    throw new LoginValidationError('invalid');
}

function validateLoginInfo(data) {
    if (data?.error) throw new LoginValidationError('server');
    const info = data?.user_info;
    if (!info || typeof info !== 'object' || Array.isArray(info)) throw new LoginValidationError('invalid');
    if (Number(info.auth) !== 1) throw new LoginValidationError('credentials');
    if (typeof info.status !== 'string' || info.status.trim().toLowerCase() !== 'active') {
        throw new LoginValidationError('inactive');
    }
    const expirationMillis = parseXtreamExpirationMillis(info.exp_date);
    if (expirationMillis != null && expirationMillis < Date.now()) throw new LoginValidationError('expired');
    if (typeof data.stream_base !== 'string' || !data.stream_base.trim()) throw new LoginValidationError('invalid');
    return { info, expirationMillis };
}

function friendlyLoginError(error) {
    if (error instanceof LoginValidationError) {
        switch (error.code) {
            case 'credentials': return 'Usuario o contraseña incorrectos. Revisa tus datos e intenta nuevamente.';
            case 'expired': return 'Tu cuenta venció. Renueva tu suscripción para continuar.';
            case 'inactive': return 'La cuenta no está activa. Revisa el estado de tu suscripción con tu proveedor.';
            case 'invalid': return 'No se pudieron validar los datos de la cuenta. Revisa la información e inténtalo nuevamente.';
            case 'offline': return 'Sin conexión a internet. Verifica tu conexión e intenta de nuevo.';
            case 'server': return 'No fue posible conectar con el servidor. Intenta más tarde.';
        }
    }
    if (!navigator.onLine || error instanceof TypeError) {
        return 'Sin conexión a internet. Verifica tu conexión e intenta de nuevo.';
    }
    return 'No fue posible validar o sincronizar tu cuenta. Intenta más tarde.';
}

document.getElementById('server').addEventListener('change', (event) => {
    localStorage.setItem('iptv_server', event.target.value);
});

document.getElementById('toggle-pass').onclick = () => {
    const p = document.getElementById('password');
    p.type = p.type === 'password' ? 'text' : 'password';
};

async function callApi(params = {}) {
    const fd = new FormData();
    fd.append('server', session.server);
    fd.append('username', session.username);
    fd.append('password', session.password);
    for (const k in params) fd.append(k, params[k]);
    const cacheKey = JSON.stringify([session.server, session.username, session.password, params]);
    if (apiResponseCache.has(cacheKey)) return apiResponseCache.get(cacheKey);
    const r = await fetch('api.php', { method: 'POST', body: fd });
    const data = await r.json();
    if (r.ok && !data?.error
        && !(Object.keys(params).length === 0 && data?.user_info && Number(data.user_info.auth) !== 1)) {
        apiResponseCache.set(cacheKey, data);
    }
    return data;
}

async function drainApi(params = {}) {
    const fd = new FormData();
    fd.append('server', session.server);
    fd.append('username', session.username);
    fd.append('password', session.password);
    for (const key in params) fd.append(key, params[key]);
    const response = await fetch('api.php', { method: 'POST', body: fd });
    if (!response.ok) throw new Error(`Error HTTP ${response.status}`);
    if (!response.body?.getReader) {
        const result = await response.json();
        if (result.error) throw new Error(result.error);
        return;
    }
    const reader = response.body.getReader();
    while (!(await reader.read()).done) {
        // Consume each chunk without materializing large catalogs in memory.
    }
}

document.getElementById('login-form').onsubmit = async (e) => {
    e.preventDefault();
    const err = document.getElementById('login-error'), btn = document.getElementById('btn-login');
    err.classList.add('hidden'); btn.textContent = 'Entrando...'; btn.disabled = true;
    session.server = document.getElementById('server').value;
    localStorage.setItem('iptv_server', session.server);
    session.username = document.getElementById('username').value.trim();
    session.password = document.getElementById('password').value.trim();
    try {
        if (!navigator.onLine) throw new LoginValidationError('offline');
        const data = await callApi();
        const { info } = validateLoginInfo(data);
        session.dns = data.stream_base;
        session.info = info;
        const syncScreen = document.getElementById('sync-screen');
        syncScreen.classList.remove('hidden');
        syncScreen.classList.add('flex');
        const syncSteps = [
            { label: 'Descargando categorías...', actions: ['get_vod_categories', 'get_series_categories', 'get_live_categories'] },
            { label: 'Descargando películas...', actions: ['get_vod_streams'] },
            { label: 'Descargando series...', actions: ['get_series'] },
            { label: 'Descargando canales en vivo...', actions: ['get_live_streams'] },
        ];
        for (const [index, step] of syncSteps.entries()) {
            document.getElementById('sync-message').textContent = step.label;
            document.getElementById('sync-progress').style.width = `${8 + ((index + 1) * 23)}%`;
            for (const action of step.actions) {
                await drainApi({ action });
            }
        }
        const account = {
            server: session.server,
            username: session.username,
            password: session.password,
            expDateMillis: parseXtreamExpirationMillis(info.exp_date),
        };
        savedAccounts = savedAccounts.filter(item =>
            item.server !== account.server || item.username !== account.username
        );
        savedAccounts.push(account);
        persistSavedAccounts();
        renderSavedAccounts();
        if (document.getElementById('remember-me').checked) {
            localStorage.setItem('iptv_creds', JSON.stringify({
                username: session.username,
                password: session.password,
                server: session.server,
            }));
        } else {
            localStorage.removeItem('iptv_creds');
        }
        fillAccountCard();
        showAccountStatus();
        document.getElementById('login-screen').classList.add('hidden');
        document.getElementById('app-screen').classList.remove('hidden');
        syncScreen.classList.add('hidden');
        syncScreen.classList.remove('flex');
        switchHomeSub('vod');
    } catch (ex) {
        err.textContent = friendlyLoginError(ex); err.classList.remove('hidden');
        const syncScreen = document.getElementById('sync-screen');
        syncScreen.classList.add('hidden');
        syncScreen.classList.remove('flex');
    } finally { btn.textContent = 'Entrar'; btn.disabled = false; }
};

function showAccountStatus() {
    const info = session.info;
    const modal = document.getElementById('account-modal');
    const expirationMillis = parseXtreamExpirationMillis(info.exp_date);
    const expiresAt = expirationMillis == null ? null : new Date(expirationMillis);
    const sameLocalDay = expiresAt && expiresAt.getFullYear() === new Date().getFullYear()
        && expiresAt.getMonth() === new Date().getMonth()
        && expiresAt.getDate() === new Date().getDate();
    document.getElementById('modal-username').textContent = info.username || session.username;
    document.getElementById('modal-type').textContent = String(info.is_trial) === '1' ? 'DEMO' : 'PREMIUM';
    document.getElementById('modal-expiration').textContent = `Vence: ${expiresAt
        ? new Intl.DateTimeFormat('es', { day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit', hour12: false }).format(expiresAt)
        : 'Ilimitado'}`;
    document.getElementById('modal-expiring-today').classList.toggle('hidden', !sameLocalDay);
    document.getElementById('modal-connections').textContent = `${info.active_cons || 0}/${info.max_connections || 1}`;
    const remainingDays = expiresAt ? Math.max(0, Math.ceil((expiresAt.getTime() - Date.now()) / 86400000)) : null;
    document.getElementById('modal-warning').textContent = expiresAt
        ? (remainingDays === 0 ? 'Tu cuenta vence hoy. Renueva para evitar interrupciones.' : `Tu cuenta vence en ${remainingDays} días.`)
        : 'Tu cuenta no tiene fecha de vencimiento.';
    modal.classList.remove('hidden');
    let remaining = 8;
    const closeButton = document.getElementById('account-close');
    closeButton.textContent = `Cerrar (${remaining})`;
    const timer = window.setInterval(() => {
        remaining -= 1;
        if (remaining <= 0) {
            window.clearInterval(timer);
            modal.classList.add('hidden');
            return;
        }
        closeButton.textContent = `Cerrar (${remaining})`;
    }, 1000);
    closeButton.onclick = () => {
        window.clearInterval(timer);
        modal.classList.add('hidden');
    };
}

function fillAccountCard() {
    const i = session.info;
    document.getElementById('set-server-name').textContent =
        document.getElementById('server').selectedOptions[0].textContent;
    document.getElementById('set-username').textContent = i.username;
    document.getElementById('set-status').textContent = String(i.is_trial) === '1' ? 'CUENTA DEMO' : 'ACTIVA';
    document.getElementById('set-cons').textContent = `${i.active_cons || 0}/${i.max_connections || 1}`;
    const expirationMillis = parseXtreamExpirationMillis(i.exp_date);
    if (expirationMillis != null) {
        const expMs = expirationMillis;
        document.getElementById('set-exp').textContent = new Intl.DateTimeFormat('es', { day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit', hour12: false }).format(new Date(expMs));
        const remaining = Math.max(0, Math.ceil((expMs - Date.now()) / 86400000));
        document.getElementById('set-days').textContent = remaining === 0 ? 'HOY' : remaining;
        document.querySelector('#set-days').nextElementSibling.textContent = remaining === 0 ? 'vence' : 'días';
    } else {
        document.getElementById('set-exp').textContent = 'Ilimitado';
        document.getElementById('set-days').textContent = '∞';
    }
}

document.getElementById('btn-logout').onclick = () => { if (hls) hls.destroy(); location.reload(); };

document.addEventListener("keydown", (event) => {
    if (event.key === "Escape" && !document.getElementById("media-modal").classList.contains("hidden")) {
        closeMediaModal();
    }
    if (event.key === "Escape") document.getElementById("downloads-view").classList.add("hidden");
});
document.getElementById("downloads-close").onclick = () => document.getElementById("downloads-view").classList.add("hidden");

function switchTab(tab) {
    ['inicio','vivo','partidos','dramabox','ajustes'].forEach(t => {
        document.getElementById('tab-' + t).classList.toggle('hidden', t !== tab);
        const nav = document.getElementById('nav-' + t);
        nav.classList.toggle('tab-active', t === tab);
        nav.classList.toggle('text-zinc-500', t !== tab);
    });
    if (tab === 'vivo' && !tabCache.liveInitialized) initLive();
    if (tab === 'partidos' && !tabCache.sportsInitialized) initPartidos();
    if (tab === 'dramabox' && !tabCache.dramaInitialized) initDramabox();
}

let heroTimer = null;
async function switchHomeSub(type) {
    homeType = type;
    selectedHomeCategoryId = null;
    document.getElementById("sub-vod").className = type === "vod" ? "pb-1.5 border-b-2 border-[#ff5e00] text-white" : "pb-1.5 border-b-2 border-transparent text-zinc-400";
    document.getElementById("sub-series").className = type === "series" ? "pb-1.5 border-b-2 border-[#ff5e00] text-white" : "pb-1.5 border-b-2 border-transparent text-zinc-400";
    document.getElementById("home-grid-title").innerHTML = `<span class="text-[#ff5e00] mr-1">🔥</span> ${type === "vod" ? "HOY RECOMIENDA" : "SERIES DESTACADAS"}`;
    const catKey = type === "vod" ? "vodCategories" : "seriesCategories";
    let cats = tabCache[catKey];
    if (!cats) {
        cats = await callApi({ action: type === "vod" ? "get_vod_categories" : "get_series_categories" });
        tabCache[catKey] = Array.isArray(cats) ? cats : [];
    }
    const box = document.getElementById("home-cats"); box.innerHTML = "";
    if (!Array.isArray(cats)) cats = [];

    platformBrands.forEach((platform) => {
        const b = document.createElement("button");
        b.innerHTML = `<span class="block text-[12px] font-black tracking-tight leading-tight">${platform.name}</span>`;
        b.className = `w-28 h-20 px-3 rounded-2xl ${platform.style} border border-white/10 hover:scale-[1.03] active:scale-[0.98] flex items-center justify-center text-center shrink-0 transition shadow-lg`;
        b.setAttribute("type", "button");
        b.setAttribute("aria-label", `Filtrar ${platform.name}`);
        b.onclick = () => {
            document.querySelectorAll("#home-cats button").forEach(x => x.style.borderColor = "#27272a");
            b.style.borderColor = "#ffffff";
            loadPlatformItems(platform);
        };
        box.appendChild(b);
    });

    if (platformBrands.length) box.firstElementChild?.click();
}

function openCategoryDrawer() {
    const drawer = document.getElementById("category-drawer");
    const list = document.getElementById("category-drawer-list");
    const search = document.getElementById("category-drawer-search");
    search.value = "";
    const cats = tabCache[homeType === "vod" ? "vodCategories" : "seriesCategories"] || [];
    document.getElementById("category-drawer-title").textContent =
        homeType === "vod" ? "Categorías de Películas" : "Categorías de Series";
    search.placeholder = homeType === "vod" ? "Buscar Películas..." : "Buscar Series...";
    document.getElementById("category-all-label").textContent =
        homeType === "vod" ? "Todas las Películas" : "Todas las Series";
    document.getElementById("category-all-check").classList.toggle("hidden", selectedHomeCategoryId !== null);

    const renderCategories = () => {
        const query = normalizePlatformText(search.value);
        list.innerHTML = "";
        cats.filter(category => {
            if (!query) return true;
            return normalizePlatformText(category.category_name).includes(query);
        }).forEach(category => {
            const button = document.createElement("button");
            button.type = "button";
            button.className = "w-full rounded-xl border border-zinc-800 bg-[#1a1a1a] px-3 py-3 text-left text-xs font-semibold hover:border-[#ff5e00] transition flex items-center gap-3";
            button.innerHTML = `<i class="fa-solid fa-folder-open text-[#ff5500]" aria-hidden="true"></i><span class="flex-1 truncate"></span><i class="fa-solid fa-check text-[#ff5500] ${String(category.category_id) === String(selectedHomeCategoryId) ? "" : "hidden"}" aria-hidden="true"></i>`;
            button.querySelector("span").textContent = category.category_name;
            button.onclick = () => {
                selectedHomeCategoryId = category.category_id;
                closeCategoryDrawer();
                loadHomeItems(category.category_id);
                document.getElementById("home-grid-title").innerHTML =
                    `<i class="fa-solid fa-folder-open text-[#ff5e00] mr-1"></i>${escapeHtml(category.category_name)}`;
            };
            list.appendChild(button);
        });
        if (!list.children.length) {
            list.innerHTML = '<p class="text-xs text-zinc-500 text-center py-8">No se encontraron categorías.</p>';
        }
    };

    renderCategories();
    search.oninput = renderCategories;
    drawer.classList.remove("hidden");
}

function closeCategoryDrawer() {
    document.getElementById("category-drawer").classList.add("hidden");
}

async function loadAllHomeItems() {
    const items = await callApi({ action: homeType === "vod" ? "get_vod_streams" : "get_series" });
    homeItems = (Array.isArray(items) ? items : []).filter(item => !isExcludedHeroItem(item));
    document.getElementById("home-grid-title").innerHTML =
        `<i class="fa-solid fa-fire text-[#ff5e00] mr-1"></i>${homeType === "vod" ? "Todos los estrenos" : "Todas las series"}`;
    startHeroCarousel(homeItems.slice(0, 5));
    renderPosterGrid(homeItems.slice(0, 60), "home-grid", homeType);
}

document.getElementById("home-filter-btn").onclick = openCategoryDrawer;
document.getElementById("category-drawer-close").onclick = closeCategoryDrawer;
document.getElementById("category-drawer-backdrop").onclick = closeCategoryDrawer;
document.getElementById("category-all").onclick = () => {
    selectedHomeCategoryId = null;
    document.getElementById("category-all-check").classList.remove("hidden");
    closeCategoryDrawer();
    loadAllHomeItems();
};

function normalizePlatformText(value) {
    return String(value || "")
        .normalize("NFD").replace(/[\u0300-\u036f]/g, "")
        .replace(/[^a-z0-9+]+/gi, " ")
        .trim().toLowerCase();
}

async function loadPlatformItems(platform) {
    const cats = tabCache[homeType === "vod" ? "vodCategories" : "seriesCategories"] || [];
    const matchingCategories = cats.filter(c => {
        const name = normalizePlatformText(c.category_name);
        return platform.tokens.some(token => name.includes(normalizePlatformText(token)));
    });

    const itemCache = tabCache[homeType === "vod" ? "vodItemsByCategory" : "seriesItemsByCategory"];
    const categoriesToLoad = matchingCategories.length
        ? matchingCategories
        : cats;
    let items = [];

    for (const category of categoriesToLoad) {
        let categoryItems = itemCache.get(category.category_id);
        if (!categoryItems) {
            categoryItems = await callApi({
                action: homeType === "vod" ? "get_vod_streams" : "get_series",
                category_id: category.category_id,
            });
            categoryItems = Array.isArray(categoryItems) ? categoryItems : [];
            itemCache.set(category.category_id, categoryItems);
        }
        items.push(...categoryItems);
    }

    if (matchingCategories.length === 0) {
        const platformTokens = platform.tokens.map(normalizePlatformText);
        items = items.filter(item => {
            const text = normalizePlatformText(`${item.name || ""} ${item.category_name || ""}`);
            return platformTokens.some(token => text.includes(token));
        });
    }

    const unique = new Map();
    items.forEach(item => unique.set(homeType === "vod" ? item.stream_id : item.series_id, item));
    homeItems = [...unique.values()].filter(item => !isExcludedHeroItem(item));
    document.getElementById("home-grid-title").innerHTML =
        `<span class="text-[#ff5e00] mr-1">🔥</span> ${platform.name}`;
    startHeroCarousel(homeItems.slice(0, 5));
    renderPosterGrid(homeItems.slice(0, 60), "home-grid", homeType);
}
async function loadHomeItems(catId) {
    const items = await callApi({ action: homeType === "vod" ? "get_vod_streams" : "get_series", category_id: catId });
    homeItems = Array.isArray(items) ? items : [];
    startHeroCarousel(homeItems.slice(0, 5));
    renderPosterGrid(homeItems.slice(0, 60), "home-grid", homeType);
}

function isExcludedHeroItem(item) {
    const category = (tabCache[homeType === "vod" ? "vodCategories" : "seriesCategories"] || [])
        .find(entry => String(entry.category_id) === String(item?.category_id));
    const text = normalizePlatformText(`${item?.name || ""} ${item?.category_name || ""} ${category?.category_name || ""}`);
    return /\b(karaoke|videos? musicales?|conciertos?|audiolibros?|adultos)\b/.test(text);
}

function startHeroCarousel(slides) {
    if (heroTimer) clearTimeout(heroTimer);
    slides = slides.filter(item => !isExcludedHeroItem(item));
    heroSlides = slides;
    heroIdx = 0;
    if (!slides.length) return;
    renderHeroSlide(heroIdx);
    scheduleHeroAdvance();
}

function renderHeroSlide(index) {
    if (!heroSlides.length) return;
    heroIdx = (index + heroSlides.length) % heroSlides.length;
    const item = heroSlides[heroIdx];
    document.getElementById("hero-title").textContent = item.name;
    document.getElementById("hero-img").src = item.stream_icon || item.cover || "";
    const rawYear = item.year || item.releaseDate || item.released || item.added || "";
    const year = String(rawYear).slice(0, 4);
    document.getElementById("hero-year").textContent = /^\d{4}$/.test(year) ? year : "Estreno";
    document.getElementById("hero-play-btn").onclick = () => homeType === "vod" ? openMovieDetail(item) : openSeries(item);
    const dots = document.getElementById("hero-dots");
    dots.innerHTML = heroSlides.map((_, dot) =>
        `<button type="button" aria-label="Mostrar destacado ${dot + 1}" class="h-1.5 rounded-full transition-all ${dot === heroIdx ? "w-4 bg-[#ff5500]" : "w-1.5 bg-white/40"}"></button>`,
    ).join("");
    [...dots.children].forEach((button, dot) => {
        button.onclick = () => { renderHeroSlide(dot); scheduleHeroAdvance(); };
    });
}

function scheduleHeroAdvance() {
    if (heroTimer) clearTimeout(heroTimer);
    if (heroSlides.length < 2 || heroPaused) return;
    heroTimer = setTimeout(() => {
        renderHeroSlide(heroIdx + 1);
        scheduleHeroAdvance();
    }, 4000);
}
function renderPosterGrid(list, gridId, mode) {
    const g = document.getElementById(gridId); g.innerHTML = '';
    const favorites = getWebFavorites();
    list.forEach(it => {
        const id = mode === 'vod' ? it.stream_id : it.series_id;
        const favoriteKey = `${mode}:${id}`;
        const isFavorite = favorites.some(saved => saved.key === favoriteKey);
        const d = document.createElement('div');
        d.className = 'bg-[#141414] rounded-xl overflow-hidden cursor-pointer border border-zinc-800 hover:border-[#ff5500] transition';
        d.innerHTML = `<div class="poster-placeholder relative aspect-[2/3] flex items-center justify-center overflow-hidden bg-[#1c1c1c]">
            <i class="fa-solid ${mode === 'series' ? 'fa-clapperboard' : 'fa-image'} text-xl opacity-70" aria-hidden="true"></i>
            <img alt="" class="absolute inset-0 w-full h-full object-cover opacity-0 transition-opacity duration-300">
            <button type="button" aria-label="${isFavorite ? 'Quitar de Mi Lista' : 'Guardar en Mi Lista'}" class="absolute right-1.5 top-1.5 z-10 rounded-full bg-black/70 p-2 text-[#ff5500]">
              <i class="fa-solid fa-heart ${isFavorite ? '' : 'opacity-70'}" aria-hidden="true"></i>
            </button>
        </div><p class="p-1.5 text-[11px] font-semibold truncate">${escapeHtml(it.name || '')}</p>`;
        const img = d.querySelector('img');
        img.src = it.stream_icon || it.cover || '';
        img.onload = () => { img.classList.remove('opacity-0'); };
        img.onerror = () => { img.remove(); };
        d.querySelector('button').onclick = event => {
            event.stopPropagation();
            toggleWebFavorite(it, mode);
            renderPosterGrid(list, gridId, mode);
        };
        d.onclick = () => mode === 'vod' ? openMovieDetail(it) : openSeries(it);
        g.appendChild(d);
    });
}

function getWebFavorites() {
    try { return JSON.parse(localStorage.getItem('iptv_favorites') || '[]'); }
    catch { return []; }
}

function toggleWebFavorite(item, mode) {
    const id = mode === 'vod' ? item.stream_id : item.series_id;
    const key = `${mode}:${id}`;
    const favorites = getWebFavorites().filter(saved => saved.key !== key);
    if (!getWebFavorites().some(saved => saved.key === key)) favorites.push({ key, mode, item });
    localStorage.setItem('iptv_favorites', JSON.stringify(favorites));
}

document.getElementById("hero-banner").addEventListener("pointerdown", event => {
    heroPointerStart = event.clientX;
    heroPaused = true;
    if (heroTimer) clearTimeout(heroTimer);
});
document.getElementById("hero-banner").addEventListener("pointerup", event => {
    if (heroPointerStart !== null && Math.abs(event.clientX - heroPointerStart) > 35 && heroSlides.length > 1) {
        renderHeroSlide(heroIdx + (event.clientX < heroPointerStart ? 1 : -1));
    }
    heroPointerStart = null;
    heroPaused = false;
    scheduleHeroAdvance();
});
document.getElementById("hero-banner").addEventListener("pointercancel", () => {
    heroPointerStart = null;
    heroPaused = false;
    scheduleHeroAdvance();
});

document.getElementById('home-search').oninput = (e) => {
    const q = e.target.value.toLowerCase();
    renderPosterGrid(homeItems.filter(i => (i.name || '').toLowerCase().includes(q)).slice(0, 60), 'home-grid', homeType);
};
async function openMovieDetail(m) {
    const ext = m.container_extension || "mp4";
    const directUrl = `${session.dns}/movie/${session.username}/${session.password}/${m.stream_id}.${ext}`;
    const proxyUrl  = `stream.php?s=${session.server}&t=movie&u=${encodeURIComponent(session.username)}&p=${encodeURIComponent(session.password)}&id=${m.stream_id}&ext=${ext}`;
    const vlcIntent = `intent://${directUrl.replace(/^https?:\/\//, "")}#Intent;scheme=http;package=org.videolan.vlc;end`;

    document.getElementById("modal-title").textContent = m.name;
    const body = document.getElementById("modal-body");
    body.innerHTML = "<p class=\"text-center py-6 text-zinc-400 text-xs\">Cargando ficha...</p>";
    document.getElementById("media-modal").classList.remove("hidden");

    let info = {};
    try { const res = await callApi({ action: "get_vod_info", vod_id: m.stream_id }); info = res.info || {}; } catch (e) {}
    const bg = (info.backdrop_path && info.backdrop_path[0]) ? info.backdrop_path[0] : (m.stream_icon || "");

    body.innerHTML = `
    <div id="movie-stage" class="relative w-full aspect-video bg-black rounded-xl overflow-hidden mb-3 flex items-center justify-center border border-zinc-800">
        <img src="${bg}" class="absolute inset-0 w-full h-full object-cover opacity-55">
        <button onclick="startMoviePlayer('${directUrl}', '${proxyUrl}', false)" class="relative z-10 w-14 h-14 rounded-full bg-white text-black flex items-center justify-center shadow-xl">
            <svg class="w-6 h-6 ml-0.5" fill="currentColor" viewBox="0 0 24 24"><path d="M8 5v14l11-7z"/></svg>
        </button>
    </div>
    <h2 class="text-lg font-extrabold">${m.name}</h2>
    <p class="text-xs text-zinc-400 mb-3">${info.genre || "Película"} • <span class="text-[#ff5e00]">★ ${info.rating || "7.5"}</span> • <span class="uppercase text-zinc-500">${ext}</span></p>
    <div class="grid grid-cols-2 gap-2 mb-3">
        <button onclick="startMoviePlayer('${directUrl}', '${proxyUrl}', false)" class="bg-[#ff5e00] text-white font-bold py-2.5 rounded-xl text-xs">▶ Reproducir</button>
        <a href="${vlcIntent}" class="bg-zinc-800 border border-zinc-700 text-white font-bold py-2.5 rounded-xl text-xs text-center">Abrir en VLC</a>
    </div>
    <p class="text-xs text-zinc-300 mb-2">${info.plot || ""}</p>
    <p class="text-[11px] text-zinc-400"><b>Director:</b> ${info.director || "N/A"}</p>
    <p class="text-[11px] text-zinc-400"><b>Reparto:</b> ${info.cast || "N/A"}</p>`;
}

function startMoviePlayer(directUrl, proxyUrl, useProxy = false) {
    const stage = document.getElementById("movie-stage");
    const src = useProxy ? proxyUrl : directUrl;
    const vlcIntent = `intent://${directUrl.replace(/^https?:\/\//, "")}#Intent;scheme=http;package=org.videolan.vlc;end`;

    stage.innerHTML = `
      <video id="vod-video" controls autoplay playsinline class="w-full h-full bg-black" src="${src}"></video>
      <div class="absolute top-2.5 inset-x-0 flex justify-center gap-6 pointer-events-none">
        <button onclick="document.getElementById('vod-video').currentTime-=10" class="pointer-events-auto bg-black/60 text-white text-xs font-bold px-2.5 py-1 rounded-full">↺ 10s</button>
        <button onclick="document.getElementById('vod-video').currentTime+=10" class="pointer-events-auto bg-black/60 text-white text-xs font-bold px-2.5 py-1 rounded-full">10s ↻</button>
      </div>`;

    const v = document.getElementById("vod-video");
    v.onerror = () => {
        if (!useProxy && proxyUrl) {
            startMoviePlayer(directUrl, proxyUrl, true);
            return;
        }
        stage.innerHTML = `
          <div class="p-4 text-center flex flex-col items-center justify-center gap-2 bg-[#0d0d0d] w-full h-full">
            <div class="w-9 h-9 rounded-full border-2 border-red-500 text-red-500 flex items-center justify-center font-black">!</div>
            <p class="text-xs text-zinc-200 max-w-xs">Este video usa un códec (.mkv/AC3) no soportado por el navegador o el enlace está caído.</p>
            <div class="flex gap-2 mt-1">
              <button onclick="startMoviePlayer('${directUrl}', '${proxyUrl}', false)" class="bg-[#ff5e00] text-white font-bold px-4 py-2 rounded-full text-xs">Reintentar</button>
              <a href="${vlcIntent}" class="bg-zinc-800 border border-zinc-600 text-white font-bold px-4 py-2 rounded-full text-xs">Abrir en VLC</a>
            </div>
          </div>`;
    };
}
async function initLive() {
    if (!tabCache.liveCategories) {
        tabCache.liveCategories = await callApi({ action: 'get_live_categories' });
    }
    const cats = tabCache.liveCategories;
    const ul = document.getElementById('live-cats'); ul.innerHTML = '';
    if (!Array.isArray(cats)) return;
    tabCache.liveInitialized = true;
    cats.forEach((c, idx) => {
        const li = document.createElement('li'); li.textContent = c.category_name;
        li.className = 'px-3 py-3 cursor-pointer hover:bg-zinc-800 truncate font-semibold text-zinc-300';
        li.onclick = () => { document.getElementById('active-cat-label').textContent = c.category_name; loadLiveChannels(c.category_id); };
        ul.appendChild(li); if (idx === 0) li.click();
    });
}
async function loadLiveChannels(catId) {
    let list = tabCache.liveItemsByCategory.get(catId);
    if (!list) {
        list = await callApi({ action: 'get_live_streams', category_id: catId });
        tabCache.liveItemsByCategory.set(catId, Array.isArray(list) ? list : []);
    }
    liveChannels = Array.isArray(list) ? list : []; renderLiveChannels(liveChannels);
}
function renderLiveChannels(list) {
    const ul = document.getElementById('live-channels'); ul.innerHTML = '';
    list.forEach((ch, idx) => {
        const li = document.createElement('li'); li.className = 'flex items-center gap-2 px-3 py-2.5 cursor-pointer hover:bg-zinc-800';
        li.innerHTML = `<span class="text-zinc-500 font-bold w-5">${idx + 1}</span><img src="${ch.stream_icon || ''}" onerror="this.style.display='none'" class="w-7 h-7 object-contain"><span class="truncate">${ch.name}</span>`;
        li.onclick = () => playLive(ch); ul.appendChild(li);
    });
}
document.getElementById('live-search').oninput = (e) => renderLiveChannels(liveChannels.filter(c => (c.name || '').toLowerCase().includes(e.target.value.toLowerCase())));
function playLive(ch) {
    const v = document.getElementById('video-player');
    const hlsUrl = `${session.dns}/live/${session.username}/${session.password}/${ch.stream_id}.m3u8`;
    const tsUrl = hlsUrl.replace(/\.m3u8(?=[?#]|$)/i, ".ts");
    const badge = document.getElementById('live-badge');
    let fallbackAttempted = false;
    v.onerror = null;
    v.onplaying = () => { badge.textContent = 'EN VIVO: ' + ch.name; };
    badge.textContent = 'Conectando: ' + ch.name;
    if (hls) hls.destroy();
    const fallbackToTs = () => {
        if (fallbackAttempted) return false;
        fallbackAttempted = true;
        if (hls) {
            hls.destroy();
            hls = null;
        }
        v.onerror = () => { badge.textContent = 'No se pudo reproducir: canal caído o formato no compatible'; };
        v.src = tsUrl;
        v.play().catch(() => { badge.textContent = 'No se pudo reproducir: canal caído o formato no compatible'; });
        return true;
    };
    if (Hls.isSupported()) {
        const player = hls = new Hls();
        player.loadSource(hlsUrl);
        player.attachMedia(v);
        player.on(Hls.Events.MANIFEST_PARSED, () => {
            badge.textContent = 'EN VIVO: ' + ch.name;
            v.play();
        });
        player.on(Hls.Events.ERROR, (_, data) => {
            if (hls !== player) return;
            if (data.fatal) {
                if (!fallbackToTs()) badge.textContent = 'No se pudo reproducir: canal caído o formato no compatible';
            }
        });
    } else {
        v.onerror = () => {
            if (!fallbackToTs()) badge.textContent = 'No se pudo reproducir: canal caído o formato no compatible';
        };
        v.src = hlsUrl;
        v.play().catch(() => { badge.textContent = 'No se pudo reproducir: canal caído o formato no compatible'; });
    }
}
let sportsMatches = [], sportsSub = "horario", selectedDayOffset = 0, sportsAvailableChannels = [];
const reminderStorageKey = "iptv_sports_reminders";
const reminderTimers = new Map();
const sportsScheduleCache = new Map();
const sportsStandingsCache = new Map();
let sportDetailTimer = null;
const sportsLeagues = [
    ["soccer/eng.1", "England"], ["soccer/esp.1", "Spain"], ["soccer/ita.1", "Italy"],
    ["soccer/ger.1", "Germany"], ["soccer/fra.1", "France"], ["soccer/por.1", "Portugal"],
    ["soccer/eng.2", "England"], ["soccer/uefa.champions", "Europe"],
    ["soccer/conmebol.libertadores", "South America"], ["soccer/conmebol.sudamericana", "South America"],
    ["soccer/arg.1", "Argentina"], ["soccer/bra.1", "Brazil"], ["soccer/col.1", "Colombia"],
    ["soccer/chi.1", "Chile"], ["soccer/uru.1", "Uruguay"], ["soccer/ecu.1", "Ecuador"], ["soccer/per.1", "Peru"],
    ["basketball/nba", "USA"], ["basketball/euroleague", "Europe"], ["basketball/bra.1", "Brazil"],
    ["football/nfl", "USA"], ["mma/ufc", "International"]
].map(([path, country]) => ({ path, country }));

function escapeHtml(value) {
    return String(value ?? "").replace(/[&<>"']/g, char => ({
        "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"
    })[char]);
}

function decodeEpgText(value) {
    if (typeof value !== "string") return "";
    if (!/^(?:[A-Za-z0-9+/]{4})*(?:[A-Za-z0-9+/]{2}==|[A-Za-z0-9+/]{3}=)?$/.test(value) || value.length < 8) return value;
    try {
        const bytes = Uint8Array.from(atob(value), char => char.charCodeAt(0));
        const decoded = new TextDecoder("utf-8", { fatal: true }).decode(bytes).trim();
        return decoded && !/[\u0000-\u0008\u000B\u000C\u000E-\u001F]/.test(decoded) ? decoded : value;
    } catch {
        return value;
    }
}

function epgTimestamp(value, fallback) {
    if (value == null || value === "") return fallback;
    const numeric = Number(value);
    if (Number.isFinite(numeric) && numeric > 0) return numeric < 1e12 ? numeric * 1000 : numeric;
    const parsed = Date.parse(typeof value === "string" ? value.replace(" ", "T") : value);
    return Number.isFinite(parsed) ? parsed : fallback;
}

function sportEventId(streamId, start, title) {
    return `${streamId}:${start}:${title}`;
}

function parseSportEvents(channel, listings) {
    if (!Array.isArray(listings)) return [];
    return listings.map(program => {
        const title = decodeEpgText(program.title || program.name).trim();
        const start = epgTimestamp(program.start_timestamp ?? program.start, NaN);
        if (!title || !Number.isFinite(start)) return null;
        const end = epgTimestamp(program.stop_timestamp ?? program.end, NaN);
        return {
            id: sportEventId(channel.stream_id, start, title),
            ch: channel,
            title,
            league: channel._cat || "Deportes",
            start,
            end,
            logo: channel.stream_icon || ""
        };
    }).filter(Boolean);
}

async function fetchChannelEpg(channel) {
    let response;
    try {
        response = await callApi({ action: "get_simple_data_table", stream_id: channel.stream_id });
    } catch {
        response = null;
    }
    const primaryListings = response?.epg_listings || response?.epg_listings_data;
    if (Array.isArray(primaryListings) && primaryListings.length) return primaryListings;

    const fallback = await callApi({ action: "get_short_epg", stream_id: channel.stream_id, limit: "20" });
    if (fallback?.error) throw new Error(fallback.error);
    return fallback?.epg_listings || [];
}

async function fetchEspnSchedules() {
    const dates = Array.from({ length: 7 }, (_, offset) => {
        const day = new Date();
        day.setHours(0, 0, 0, 0);
        day.setDate(day.getDate() + offset);
        return `${day.getFullYear()}${String(day.getMonth() + 1).padStart(2, "0")}${String(day.getDate()).padStart(2, "0")}`;
    });
    const missingDates = dates.filter(date => !sportsScheduleCache.has(date));
    const requests = missingDates.flatMap(date => sportsLeagues.map(league => ({ date, league })));
    const results = await mapWithConcurrency(requests, 8, async ({ date, league }) => {
        let timeout;
        try {
            const controller = new AbortController();
            timeout = setTimeout(() => controller.abort(), 12000);
            const response = await fetch(`sports.php?league=${encodeURIComponent(league.path)}&date=${date}`, { signal: controller.signal });
            if (!response.ok) throw new Error(`ESPN HTTP ${response.status}`);
            const payload = await response.json();
            const competitionName = payload.leagues?.[0]?.name || league.path.split("/")[1];
            return { date, events: (payload.events || []).map(event => {
                const start = Date.parse(event.date);
                if (!Number.isFinite(start)) return null;
                const competition = event.competitions?.[0] || {};
                const competitors = competition.competitors || [];
                const home = competitors.find(item => item.homeAway === "home") || competitors[0];
                const away = competitors.find(item => item.homeAway === "away") || competitors[1];
                const homeTeam = home?.team?.displayName || home?.athlete?.displayName || home?.displayName || "";
                const awayTeam = away?.team?.displayName || away?.athlete?.displayName || away?.displayName || "";
                const title = homeTeam && awayTeam ? `${homeTeam} vs ${awayTeam}` : event.name;
                if (!title) return null;
                const venue = competition.venue;
                return {
                    id: `espn:${event.id}`, ch: null, title, league: competitionName, leaguePath: league.path,
                    country: league.country, homeTeam, awayTeam,
                    homeLogo: home?.team?.logo || home?.athlete?.logo || home?.logo || "",
                    awayLogo: away?.team?.logo || away?.athlete?.logo || away?.logo || "",
                    leagueLogo: payload.leagues?.[0]?.logos?.[0]?.href || "",
                    start, end: NaN, state: event.status?.type?.state || "",
                    round: competition.notes?.[0]?.headline || event.week?.text || "",
                    venue: [venue?.fullName, venue?.address?.city].filter(Boolean).join(" · ")
                };
            }).filter(Boolean) };
        } catch (error) {
            console.warn(`ESPN schedule request failed for ${league.path} ${date}`, error);
            return { date, events: [] };
        } finally {
            clearTimeout(timeout);
        }
    });
    const byDate = new Map();
    results.forEach(result => {
        if (!byDate.has(result.date)) byDate.set(result.date, []);
        byDate.get(result.date).push(...result.events);
    });
    byDate.forEach((events, date) => sportsScheduleCache.set(date,
        [...new Map(events.map(event => [event.id, event])).values()].sort((a, b) => a.start - b.start)));
    return [...new Map(dates.flatMap(date => sportsScheduleCache.get(date) || [])
        .map(event => [event.id, event])).values()].sort((a, b) => a.start - b.start);
}

async function mapWithConcurrency(items, concurrency, callback) {
    const results = new Array(items.length);
    let next = 0;
    await Promise.all(Array.from({ length: Math.min(concurrency, items.length) }, async () => {
        while (next < items.length) {
            const index = next++;
            results[index] = await callback(items[index]);
        }
    }));
    return results;
}

async function initPartidos() {
    const box = document.getElementById("sports-channels");
    box.innerHTML = "<p class=\"text-center text-zinc-500 text-xs py-8\">Cargando horarios deportivos del servidor...</p>";
    try {
        let channelGroups = [];
        try {
            const cats = await callApi({ action: "get_live_categories" });
            if (!Array.isArray(cats)) throw new Error(cats?.error || "No se pudieron cargar las categorías deportivas");
            const sportCats = cats.filter(c => /evento|deport|sport|futbol|football|soccer|espn|fox|liga|nba|nfl|uefa|bein|tyc|win|goltv|tnt/i.test(c.category_name || ""));
            channelGroups = await Promise.all(sportCats.map(async category => {
                try {
                    const list = await callApi({ action: "get_live_streams", category_id: category.category_id });
                    if (!Array.isArray(list)) throw new Error(list?.error || `No se pudieron cargar los canales de ${category.category_name}`);
                    return list.map(channel => ({ ...channel, _cat: category.category_name }));
                } catch (error) {
                    console.warn(`Xtream channel lookup failed for ${category.category_name}`, error);
                    return [];
                }
            }));
        } catch (error) {
            console.warn("Xtream sports channel lookup failed; trying ESPN", error);
        }
        const channels = [...channelGroups.flat(), ...liveChannels];
        sportsAvailableChannels = [...new Map(channels.map(channel => [String(channel.stream_id ?? channel.id), channel])).values()];
        sportsMatches = await fetchEspnSchedules();
        scheduleReminderNotifications();
        buildDaysBar();
        tabCache.sportsInitialized = true;
        renderSportsView();
    } catch (error) {
        box.innerHTML = `<div class="text-center text-zinc-400 text-xs py-8"><p>${escapeHtml(error.message || "No hay partidos disponibles en los próximos 7 días")}</p><button onclick="initPartidos()" class="mt-3 rounded-lg bg-[#FF6B00] px-4 py-2 font-bold text-white">Reintentar</button></div>`;
    }
}

function switchSportsSub(sub) {
    sportsSub = sub;
    ["horario", "ligas", "dias"].forEach(t => {
        const el = document.getElementById("sp-tab-" + t);
        const active = t === sub;
        el.className = active ? "pb-2.5 border-b-2 border-[#FF6B00] text-[#FF6B00]" : "pb-2.5 border-b-2 border-transparent text-zinc-400";
    });
    document.getElementById("sports-days-bar").classList.toggle("hidden", sub !== "dias");
    renderSportsView();
}

function buildDaysBar() {
    const bar = document.getElementById("sports-days-bar");
    const daysNames = ["Dom", "Lun", "Mar", "Mié", "Jue", "Vie", "Sáb"];
    bar.innerHTML = "";
    for (let i = 0; i < 7; i++) {
        const d = new Date();
        d.setHours(0, 0, 0, 0);
        d.setDate(d.getDate() + i);
        const label = i === 0 ? "Hoy" : (i === 1 ? "Mañana" : daysNames[d.getDay()]);
        const dateStr = String(d.getDate()).padStart(2, "0") + "/" + String(d.getMonth() + 1).padStart(2, "0");
        const btn = document.createElement("button");
        btn.className = `px-3.5 py-2 rounded-xl border text-center shrink-0 transition ${i === selectedDayOffset ? "bg-[#FF6B00] border-[#FF6B00] text-white shadow-lg shadow-orange-950/40" : "bg-[#141414] border-zinc-800 text-zinc-400"}`;
        btn.innerHTML = `<span class="block text-xs font-extrabold">${label}</span><span class="block text-[10px] opacity-80">${dateStr}</span>`;
        btn.onclick = () => { selectedDayOffset = i; buildDaysBar(); renderSportsView(); };
        bar.appendChild(btn);
    }
}

function readSportReminders() {
    return JSON.parse(localStorage.getItem(reminderStorageKey) || "[]");
}

function scheduleReminderNotifications() {
    if (!("Notification" in window) || Notification.permission !== "granted") return;
    const reminders = new Set(readSportReminders());
    sportsMatches.forEach(event => {
        if (!reminders.has(event.id) || event.start <= Date.now() || reminderTimers.has(event.id)) return;
        const delay = event.start - Date.now();
        if (delay > 2147483647) return;
        const timer = setTimeout(() => {
            if (Notification.permission === "granted") {
                new Notification(event.title, { body: `El evento comienza ahora en ${event.ch?.name || event.league}` });
            }
            reminderTimers.delete(event.id);
        }, delay);
        reminderTimers.set(event.id, timer);
    });
}

async function toggleSportReminder(index, button) {
    const event = sportsMatches[index];
    if (!event) return;
    const eventId = event.id;
    const reminders = new Set(readSportReminders());
    if (reminders.has(eventId)) {
        reminders.delete(eventId);
        const timer = reminderTimers.get(eventId);
        if (timer) clearTimeout(timer);
        reminderTimers.delete(eventId);
    } else {
        reminders.add(eventId);
        if ("Notification" in window && Notification.permission === "default") {
            await Notification.requestPermission();
        }
    }
    localStorage.setItem(reminderStorageKey, JSON.stringify([...reminders]));
    button.classList.toggle("text-[#FF6B00]", reminders.has(eventId));
    button.classList.toggle("text-zinc-500", !reminders.has(eventId));
    button.setAttribute("aria-pressed", String(reminders.has(eventId)));
    button.title = reminders.has(eventId) ? "Desactivar recordatorio" : "Activar recordatorio";
    scheduleReminderNotifications();
}

function eventDateKey(timestamp) {
    const date = new Date(timestamp);
    return `${date.getFullYear()}-${date.getMonth()}-${date.getDate()}`;
}

function selectedSportsDateKey() {
    const date = new Date();
    date.setHours(0, 0, 0, 0);
    date.setDate(date.getDate() + selectedDayOffset);
    return eventDateKey(date.getTime());
}

function matchRowHtml(event, reminders) {
    const reminded = reminders.has(event.id);
    const now = Date.now();
    const isLive = event.state === "in" || (Number.isFinite(event.end) && event.start <= now && event.end > now);
    const isFinished = event.state === "post" || (Number.isFinite(event.end) && event.end <= now);
    const eventDate = new Date(event.start);
    const today = new Date();
    const tomorrow = new Date();
    tomorrow.setDate(tomorrow.getDate() + 1);
    const sameDay = (a, b) => a.getFullYear() === b.getFullYear() && a.getMonth() === b.getMonth() && a.getDate() === b.getDate();
    const dayLabel = sameDay(eventDate, today) ? "Hoy" : sameDay(eventDate, tomorrow) ? "Mañana" : new Intl.DateTimeFormat("es-ES", { day: "2-digit", month: "2-digit" }).format(eventDate);
    const time = new Intl.DateTimeFormat("es-ES", { hour: "2-digit", minute: "2-digit" }).format(eventDate);
    const eventIndex = sportsMatches.indexOf(event);
    const homeLogo = event.homeLogo ? `<img src="${escapeHtml(event.homeLogo)}" alt="" onerror="this.style.display='none'" class="w-7 h-7 object-contain shrink-0">` : "";
    const awayLogo = event.awayLogo ? `<img src="${escapeHtml(event.awayLogo)}" alt="" onerror="this.style.display='none'" class="w-7 h-7 object-contain shrink-0">` : "";
    const center = event.homeTeam && event.awayTeam
        ? `<div class="flex items-center justify-center gap-2 text-xs font-bold text-white min-w-0">
            ${homeLogo}<span class="truncate">${escapeHtml(event.homeTeam)}</span>
            <span class="text-zinc-500 text-[10px] shrink-0">vs</span>
            ${awayLogo}<span class="truncate">${escapeHtml(event.awayTeam)}</span>
          </div>`
        : `<div class="truncate text-xs font-extrabold text-white">${escapeHtml(event.title)}</div>`;
    return `
      <div class="py-3 px-1 flex items-center justify-between gap-2 hover:bg-zinc-900/60 transition">
        <button type="button" onclick="openSportDetail(${eventIndex})" class="flex-1 flex items-center gap-2 min-w-0 text-left">
          <div class="w-14 text-center shrink-0"><span class="block text-[9px] font-bold text-zinc-400">${dayLabel}</span><span class="block text-[11px] font-black text-[#FF6B00]">${time}</span></div>
          <div class="flex-1 text-center min-w-0">
            ${center}
            <span class="block text-[10px] text-zinc-500 mt-0.5 truncate">${escapeHtml(event.country)} · ${escapeHtml(event.league)}</span>
            ${isLive ? '<span class="text-[9px] font-black text-emerald-400">EN VIVO</span>' : isFinished ? '<span class="text-[9px] font-bold text-zinc-500">Finalizado</span>' : ""}
          </div>
        </button>
        <button type="button" onclick="toggleSportReminder(${eventIndex},this)" aria-label="Recordatorio de ${escapeHtml(event.title)}" aria-pressed="${reminded}" title="${reminded ? "Desactivar" : "Activar"} recordatorio" class="w-8 h-8 text-center ${reminded ? "text-[#FF6B00]" : "text-zinc-500"} hover:text-[#FF6B00] shrink-0"><i class="fa-regular fa-bell"></i></button>
        <button type="button" onclick="openSportMatch(${eventIndex})" aria-label="Reproducir ${escapeHtml(event.title)}" class="w-8 h-8 rounded-full bg-[#FF6B00] text-white flex items-center justify-center shrink-0 shadow shadow-orange-950/50">
            <svg class="w-3.5 h-3.5 ml-0.5" fill="currentColor" viewBox="0 0 24 24"><path d="M8 5v14l11-7z"/></svg>
        </button>
      </div>`;
}

function openSportMatch(eventIndex) {
    const found = sportsMatches[eventIndex];
    if (!found) return;
    const channel = channelsForSportEvent(found)[0] || found.ch;
    if (channel) { switchTab("vivo"); playLive(channel); }
    else openSportDetail(eventIndex);
}

function channelsForSportEvent(event) {
    const keywords = event.leaguePath?.startsWith("basketball/")
        ? ["espn", "nba tv", "eventos", "fox sports"]
        : event.leaguePath === "football/nfl"
            ? ["espn", "nfl", "eventos", "fox sports"]
            : event.leaguePath === "mma/ufc"
                ? ["ufc", "espn", "eventos"]
                : event.country === "Argentina"
                    ? ["espn", "d sports", "dsports", "fox sports", "tyc", "tnt sports", "eventos"]
                    : event.country === "Colombia"
                        ? ["espn", "d sports", "dsports", "win sports", "eventos"]
                        : ["espn", "d sports", "dsports", "fox sports", "tnt sports", "tyc", "win sports", "goltv", "bein", "eventos"];
    const channels = new Map();
    [...sportsAvailableChannels, ...liveChannels, ...(event.ch ? [event.ch] : [])].forEach(channel => {
        const name = String(channel.name || "").toLowerCase();
        if (!keywords.some(keyword => name.includes(keyword))) return;
        channels.set(String(channel.stream_id ?? channel.id), channel);
    });
    return [...channels.values()];
}

function sportStatusText(event, now = Date.now()) {
    const minutes = Math.max(0, Math.floor((event.start - now) / 60000));
    return event.state === "in" ? "EN VIVO" : event.state === "post" ? "Finalizado"
        : minutes >= 1440 ? `Empieza en ${Math.ceil(minutes / 1440)} días` : `Empieza en ${minutes} min`;
}

function renderSportDetail(eventIndex, standings = null) {
    const event = sportsMatches[eventIndex];
    if (!event) return;
    const channels = channelsForSportEvent(event);
    document.getElementById("modal-title").textContent = event.title;
    const teams = [event.homeTeam, event.awayTeam];
    const time = new Intl.DateTimeFormat("es-ES", { hour: "2-digit", minute: "2-digit" }).format(event.start);
    const dateLabel = new Intl.DateTimeFormat("es-ES", { weekday: "long", day: "numeric", month: "long" }).format(event.start);
    const now = Date.now();
    const status = sportStatusText(event, now);
    const matchup = teams[0] && teams[1] ? `
        <div class="flex items-center justify-around gap-3">
          <div class="min-w-0 flex-1">${event.homeLogo ? `<img src="${escapeHtml(event.homeLogo)}" alt="" class="mx-auto h-12 w-12 object-contain" onerror="this.style.display='none'">` : ""}
            <p class="mt-2 truncate text-sm font-black text-white">${escapeHtml(teams[0])}</p></div>
          <span class="text-xs font-bold text-zinc-500">VS</span>
          <div class="min-w-0 flex-1">${event.awayLogo ? `<img src="${escapeHtml(event.awayLogo)}" alt="" class="mx-auto h-12 w-12 object-contain" onerror="this.style.display='none'">` : ""}
            <p class="mt-2 truncate text-sm font-black text-white">${escapeHtml(teams[1])}</p></div>
        </div>` : `<p class="text-lg font-black text-white">${escapeHtml(event.title)}</p>`;
    const channelsHtml = channels.length ? channels.map((channel, channelIndex) => `
        <button type="button" onclick="playSportChannel(${eventIndex},${channelIndex})" class="rounded-xl bg-[#FF6B00] hover:bg-[#F56A00] px-3 py-3 text-left text-xs font-black text-white flex items-center justify-between">
          <span>▶ ${escapeHtml(channel.name)}</span>
        </button>`).join("") : '<p class="text-xs text-zinc-500">No hay canales disponibles para esta competición.</p>';
    const rows = standings === null ? '<p class="px-2 py-3 text-xs text-zinc-500">Cargando posiciones...</p>' : standings.length ? standings.map((row, index) => `
        <div class="grid grid-cols-[24px_minmax(0,1fr)_36px_40px_38px] items-center gap-1 border-t border-zinc-800 px-2 py-2 text-[10px]">
          <span class="text-zinc-500">${escapeHtml(row.rank || String(index + 1))}</span>
          <span class="flex min-w-0 items-center gap-2 text-white">${row.logo ? `<img src="${escapeHtml(row.logo)}" alt="" class="h-5 w-5 object-contain" onerror="this.style.display='none'">` : ""}<span class="truncate">${escapeHtml(row.team)}</span></span>
          <span class="text-center text-zinc-400">${escapeHtml(row.played)}</span>
          <span class="text-center text-zinc-400">${escapeHtml(row.difference)}</span>
          <span class="text-center font-bold text-white">${escapeHtml(row.points)}</span>
        </div>`).join("") : '<p class="px-2 py-3 text-xs text-zinc-500">Tabla de posiciones no disponible.</p>';
    document.getElementById("modal-body").innerHTML = `
      <div class="space-y-4">
        <div class="flex items-center gap-2 rounded-xl bg-[#FF6B00] px-3 py-2">
          <button type="button" onclick="closeMediaModal()" aria-label="Volver" class="rounded-full p-2 text-white hover:bg-black/15"><i class="fa-solid fa-arrow-left"></i></button>
          <p class="text-xs font-black text-white">${escapeHtml(event.country)} • ${escapeHtml(event.league)}${event.round ? ` - ${escapeHtml(event.round)}` : ""}</p>
        </div>
        <div class="rounded-2xl border border-zinc-800 bg-zinc-900/60 p-4 text-center">
          ${matchup}
          <p class="mt-3 text-2xl font-black text-white">${time}</p>
          <p id="sport-detail-status" class="text-xs font-black text-[#FF6B00]">${escapeHtml(status)}</p>
          <p class="mt-1 text-[11px] capitalize text-zinc-400">${escapeHtml(dateLabel)}</p>
          ${event.venue ? `<p class="mt-1 text-[11px] text-zinc-400">${escapeHtml(event.venue)}</p>` : ""}
        </div>
        <div>
          <h4 class="mb-2 text-xs font-black uppercase tracking-wide text-zinc-300">DÓNDE VERLO</h4>
          <div class="grid grid-cols-1 gap-2">${channelsHtml}</div>
        </div>
        <div>
          <h4 class="mb-2 text-xs font-black uppercase tracking-wide text-zinc-300">POSICIONES</h4>
          <div class="overflow-hidden rounded-xl border border-zinc-800 bg-[#111]">
            <div class="grid grid-cols-[24px_minmax(0,1fr)_36px_40px_38px] gap-1 bg-[#20170F] px-2 py-2 text-[9px] font-black text-[#FF6B00]"><span>#</span><span>Equipo</span><span class="text-center">PJ</span><span class="text-center">DG</span><span class="text-center">Pts</span></div>
            ${rows}
          </div>
        </div>
      </div>`;
    document.getElementById("media-modal").classList.remove("hidden");
}

async function fetchSportStandings(event) {
    if (sportsStandingsCache.has(event.leaguePath)) return sportsStandingsCache.get(event.leaguePath);
    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 12000);
    let payload;
    try {
        const response = await fetch(`sports.php?league=${encodeURIComponent(event.leaguePath)}&mode=standings`, { signal: controller.signal });
        if (!response.ok) throw new Error(`ESPN standings HTTP ${response.status}`);
        payload = await response.json();
    } finally {
        clearTimeout(timeout);
    }
    const groups = payload.children || [];
    const entries = [...(payload.standings?.entries || []), ...groups.flatMap(group => group.standings?.entries || [])];
    const uniqueEntries = [...new Map(entries.map((entry, index) => [
        entry.team?.id || entry.team?.displayName || `standing-${index}`,
        entry
    ])).values()];
    const standings = uniqueEntries.map((entry, index) => {
        const stats = entry.stats || [];
        const stat = (...names) => {
            const found = stats.find(item => names.some(name => name.toLowerCase() === String(item.name || item.abbreviation || "").toLowerCase()));
            return found?.displayValue ?? (found?.value == null ? "—" : String(found.value));
        };
        return {
            rank: stat("rank", "playoffSeed") === "—" ? String(index + 1) : stat("rank", "playoffSeed"),
            team: entry.team?.displayName || entry.team?.name || "",
            logo: entry.team?.logos?.[0]?.href || entry.team?.logo || "",
            played: stat("gamesPlayed", "GP"),
            difference: stat("pointDifferential", "DIFF"),
            points: stat("points", "PTS")
        };
    }).filter(row => row.team);
    sportsStandingsCache.set(event.leaguePath, standings);
    return standings;
}

async function openSportDetail(eventIndex) {
    const event = sportsMatches[eventIndex];
    if (!event) return;
    if (sportDetailTimer) clearInterval(sportDetailTimer);
    window.activeSportDetailId = event.id;
    renderSportDetail(eventIndex);
    sportDetailTimer = setInterval(() => {
        if (window.activeSportDetailId !== event.id) return;
        const badge = document.getElementById("sport-detail-status");
        if (badge) badge.textContent = sportStatusText(event);
    }, 30000);
    try {
        const standings = await fetchSportStandings(event);
        if (window.activeSportDetailId === event.id && !document.getElementById("media-modal").classList.contains("hidden")) {
            renderSportDetail(eventIndex, standings);
        }
    } catch (error) {
        console.warn(`ESPN standings request failed for ${event.leaguePath}`, error);
        if (window.activeSportDetailId === event.id && !document.getElementById("media-modal").classList.contains("hidden")) {
            renderSportDetail(eventIndex, []);
        }
    }
}

function playSportChannel(eventIndex, channelIndex) {
    const event = sportsMatches[eventIndex];
    if (!event) return;
    const channel = channelsForSportEvent(event)[channelIndex];
    if (!channel) return;
    closeMediaModal();
    switchTab("vivo");
    playLive(channel);
}

function renderSportsView() {
    const box = document.getElementById("sports-channels");
    if (!sportsMatches.length) {
        box.innerHTML = '<div class="flex flex-col items-center justify-center py-12 text-zinc-500"><i class="fa-regular fa-calendar text-3xl mb-3"></i><p class="text-xs">No hay partidos disponibles en los próximos 7 días</p></div>';
        return;
    }
    const reminders = new Set(readSportReminders());
    if (sportsSub === "ligas") {
        const groups = {};
        const todayEvents = sportsMatches.filter(event => eventDateKey(event.start) === selectedSportsDateKey());
        todayEvents.forEach(m => { (groups[m.league] = groups[m.league] || []).push(m); });
        if (!todayEvents.length) {
            box.innerHTML = '<div class="flex flex-col items-center justify-center py-12 text-zinc-500"><i class="fa-regular fa-calendar text-3xl mb-3"></i><p class="text-xs">No hay partidos este día</p></div>';
            return;
        }
        box.innerHTML = Object.entries(groups).map(([lg, items], idx) => {
            return `
            <div class="py-2 border-none">
              <div role="button" tabindex="0" onclick="document.getElementById('lg-body-${idx}').classList.toggle('hidden')" onkeydown="if(event.key==='Enter'||event.key===' '){event.preventDefault();this.click()}" class="bg-[#18110c] border border-[#FF6B00]/60 rounded-2xl px-3.5 py-3 flex items-center justify-between cursor-pointer">
                <div class="flex items-center gap-2.5 min-w-0">
                  ${items[0].leagueLogo ? `<img src="${escapeHtml(items[0].leagueLogo)}" alt="" class="w-7 h-7 object-contain shrink-0" onerror="this.style.display='none'">` : '<span class="w-7 h-7 rounded-full bg-zinc-800 text-[#FF6B00] flex items-center justify-center text-xs shrink-0">⚽</span>'}
                  <span class="min-w-0"><span class="block font-extrabold text-xs text-white truncate">${escapeHtml(lg)}</span><span class="block text-[9px] text-zinc-500">${escapeHtml(items[0].country)}</span></span>
                </div>
                <div class="flex items-center gap-2 shrink-0">
                  <span class="rounded-full bg-[#FF6B00] px-2 py-1 text-[10px] font-black text-white">${items.length}</span>
                  <span class="text-[#FF6B00] text-xs">▼</span>
                </div>
              </div>
              <div id="lg-body-${idx}" class="divide-y divide-zinc-900 mt-1">${items.sort((a, b) => a.start - b.start).map(event => matchRowHtml(event, reminders)).join("")}</div>
            </div>`;
        }).join("");
    } else if (sportsSub === "dias") {
        const dayKey = selectedSportsDateKey();
        const events = sportsMatches.filter(event => eventDateKey(event.start) === dayKey);
        box.innerHTML = events.length
            ? events.sort((a, b) => a.start - b.start).map(event => matchRowHtml(event, reminders)).join("")
            : '<div class="flex flex-col items-center justify-center py-12 text-zinc-500"><i class="fa-regular fa-calendar text-3xl mb-3"></i><p class="text-xs">No hay partidos este día</p></div>';
    } else {
        box.innerHTML = [...sportsMatches].sort((a, b) => a.start - b.start).map(event => matchRowHtml(event, reminders)).join("");
    }
}
async function initDramabox() {
    const cats = await callApi({ action: 'get_series_categories' });
    if (!Array.isArray(cats)) return;
    const dramaCats = cats.filter(c => normalizePlatformText(c.category_name).match(/drama|novela|short/));
    const sourceCats = dramaCats.length ? dramaCats : cats.slice(0, 1);
    const combined = new Map();
    for (const cat of sourceCats) {
        const items = await callApi({ action: 'get_series', category_id: cat.category_id });
        if (Array.isArray(items)) items.forEach(item => combined.set(item.series_id, item));
    }
    dramaItems = [...combined.values()];
    tabCache.dramaInitialized = true;
    renderPosterGrid(dramaItems.slice(0, 60), 'drama-grid', 'series');
}
document.getElementById('drama-search').oninput = (e) => renderPosterGrid(dramaItems.filter(i => (i.name || '').toLowerCase().includes(e.target.value.toLowerCase())).slice(0, 60), 'drama-grid', 'series');
async function openSeries(s) {
    document.getElementById("modal-title").textContent = s.name;
    const b = document.getElementById("modal-body"); b.innerHTML = "Cargando episodios...";
    document.getElementById("media-modal").classList.remove("hidden");
    const data = await callApi({ action: "get_series_info", series_id: s.series_id });
    const seasons = [];
    const bySeason = {};
    for (const sea in (data.episodes || {})) {
        seasons.push(sea);
        bySeason[sea] = data.episodes[sea].map(ep => {
            const ext = ep.container_extension || "mp4";
            const u = `${session.dns}/series/${session.username}/${session.password}/${ep.id}.${ext}`;
            const p = `stream.php?s=${session.server}&t=series&u=${encodeURIComponent(session.username)}&p=${encodeURIComponent(session.password)}&id=${ep.id}&ext=${ext}`;
            const vlc = `intent://${u.replace(/^https?:\/\//, "")}#Intent;scheme=http;package=org.videolan.vlc;end`;
            return { num: String(ep.episode_num || ""), title: ep.title || `Episodio ${ep.episode_num}`, u, p, vlc };
        });
    }
    window.seriesEpisodeState = { seasons, bySeason, season: seasons[0] || "", active: null };
    let html = `<div id="series-player-box" class="mb-3"></div><div id="series-season-pills" class="flex gap-2 overflow-x-auto no-scrollbar mb-3"></div><div id="series-episode-list" class="space-y-2"></div>`;
    b.innerHTML = html;
    renderSeriesSeason(window.seriesEpisodeState.season);
}
function renderSeriesSeason(season) {
    const state = window.seriesEpisodeState;
    state.season = season;
    const pills = document.getElementById("series-season-pills");
    pills.innerHTML = state.seasons.map(sea => `<button onclick="renderSeriesSeason('${sea}')" class="shrink-0 px-4 py-1.5 rounded-full text-xs font-black ${sea === season ? 'bg-[#ff5e00] text-white' : 'bg-zinc-800 text-zinc-300'}">T${sea}</button>`).join("");
    const list = document.getElementById("series-episode-list");
    list.innerHTML = (state.bySeason[season] || []).map((ep, idx) => {
        const active = state.active === ep.u;
        return `<div class="flex items-center gap-2 rounded-xl border ${active ? 'border-[#ff5e00] bg-[#ff5e00]/15' : 'border-zinc-800 bg-[#121212]'} p-2">
            <button onclick="playSeriesEp('${ep.u}','${ep.p}','${ep.vlc}','Ep. ${ep.num}','${season}',${idx})" class="min-w-0 flex-1 flex items-center gap-2 text-left">
                ${active ? '<i class="fa-solid fa-volume-high text-[#ff5e00] shrink-0"></i>' : '<i class="fa-solid fa-circle-play text-zinc-500 shrink-0"></i>'}
                <span class="min-w-0"><b class="block text-xs ${active ? 'text-[#ff5e00]' : 'text-white'}">Ep. ${ep.num}</b><span class="block truncate text-[11px] text-zinc-400">${ep.title}</span></span>
            </button>
            <a href="${ep.u}" download class="w-9 h-9 shrink-0 rounded-full border border-zinc-700 text-zinc-300 flex items-center justify-center hover:text-[#ff5e00]" aria-label="Descargar episodio"><i class="fa-solid fa-download text-xs"></i></a>
        </div>`;
    }).join("");
}
function playSeriesEp(u, p, vlc, label, season, index) {
    const state = window.seriesEpisodeState;
    state.active = u;
    renderSeriesSeason(season);
    const box = document.getElementById("series-player-box");
    box.innerHTML = `<div class="relative w-full aspect-video rounded-xl overflow-hidden bg-black">
        <video id="series-video" controls autoplay playsinline class="w-full h-full object-contain" src="${u}" onerror="this.onerror=null;this.src='${p}'"></video>
        <div class="absolute bottom-0 inset-x-0 bg-gradient-to-t from-black/90 to-transparent px-3 pb-2 pt-8 pointer-events-none">
          <input id="series-progress" type="range" min="0" max="100" value="0" class="w-full accent-[#ff5e00] pointer-events-auto">
          <div class="flex items-center justify-between mt-1 text-[11px] font-bold pointer-events-auto">
            <span id="series-time" class="text-white">00:00 / 00:00</span>
            <div class="flex items-center gap-2">
              <button id="series-next" class="text-white bg-[#ff5e00] rounded-full px-3 py-1">Siguiente episodio &gt;|</button>
              <button onclick="toggleSeriesFullscreen()" class="w-8 h-8 rounded-full bg-black/70 text-white flex items-center justify-center"><i class="fa-solid fa-expand"></i></button>
            </div>
          </div>
        </div>
      </div>`;
    const video = document.getElementById("series-video");
    const progress = document.getElementById("series-progress");
    const time = document.getElementById("series-time");
    const formatTime = s => `${Math.floor(s / 60).toString().padStart(2,"0")}:${Math.floor(s % 60).toString().padStart(2,"0")}`;
    video.addEventListener("timeupdate", () => {
        const d = Number.isFinite(video.duration) ? video.duration : 0;
        progress.value = d ? (video.currentTime / d * 100) : 0;
        time.textContent = `${formatTime(video.currentTime)} / ${formatTime(d)}`;
    });
    progress.oninput = () => { if (Number.isFinite(video.duration)) video.currentTime = video.duration * progress.value / 100; };
    document.getElementById("series-next").onclick = () => playNextSeriesEpisode(season, index);
}
function playNextSeriesEpisode(season, index) {
    const eps = window.seriesEpisodeState.bySeason[season] || [];
    const next = eps[index + 1];
    if (next) playSeriesEp(next.u, next.p, next.vlc, `Ep. ${next.num}`, season, index + 1);
    else {
        const seasonIndex = window.seriesEpisodeState.seasons.indexOf(season);
        const nextSeason = window.seriesEpisodeState.seasons[seasonIndex + 1];
        const first = nextSeason ? window.seriesEpisodeState.bySeason[nextSeason]?.[0] : null;
        if (first) playSeriesEp(first.u, first.p, first.vlc, `Ep. ${first.num}`, nextSeason, 0);
    }
}
function toggleSeriesFullscreen() {
    const box = document.getElementById("series-player-box").firstElementChild;
    if (!document.fullscreenElement) {
        (box.requestFullscreen || box.webkitRequestFullscreen)?.call(box);
        document.getElementById("app-screen").classList.add("hidden");
        document.querySelector("nav.fixed.bottom-0")?.classList.add("hidden");
    } else {
        document.exitFullscreen();
        document.getElementById("app-screen").classList.remove("hidden");
        document.querySelector("nav.fixed.bottom-0")?.classList.remove("hidden");
    }
}
function closeMediaModal() {
    if (document.fullscreenElement) document.exitFullscreen();
    if (sportDetailTimer) {
        clearInterval(sportDetailTimer);
        sportDetailTimer = null;
    }
    window.activeSportDetailId = null;
    document.getElementById('modal-body').innerHTML = '';
    document.getElementById('media-modal').classList.add('hidden');
    document.getElementById("app-screen").classList.remove("hidden");
    document.querySelector("nav.fixed.bottom-0")?.classList.remove("hidden");
}
document.addEventListener("fullscreenchange", () => {
    if (!document.fullscreenElement) {
        document.getElementById("app-screen").classList.remove("hidden");
        document.querySelector("nav.fixed.bottom-0")?.classList.remove("hidden");
    }
});
function refreshCache() {
    apiResponseCache.clear();
    tabCache.vodCategories = null;
    tabCache.seriesCategories = null;
    tabCache.liveCategories = null;
    tabCache.liveInitialized = false;
    tabCache.sportsInitialized = false;
    tabCache.dramaInitialized = false;
    tabCache.vodItemsByCategory.clear();
    tabCache.seriesItemsByCategory.clear();
    tabCache.liveItemsByCategory.clear();
    switchHomeSub('vod');
    alert('Catálogo actualizado');
}

function localStorageBytes() {
    let bytes = 0;
    for (const key of Object.keys(localStorage)) {
        bytes += (key.length + (localStorage.getItem(key) || '').length) * 2;
    }
    return bytes;
}

function formatBytes(bytes) {
    if (bytes >= 1024 * 1024) return `${(bytes / 1024 / 1024).toFixed(1)} MB`;
    return `${Math.max(1, Math.ceil(bytes / 1024))} KB`;
}

function updateCacheSize() {
    const el = document.getElementById('cache-size');
    if (el) el.textContent = formatBytes(localStorageBytes());
}

function clearWebCache() {
    apiResponseCache.clear();
    tabCache.vodCategories = null;
    tabCache.seriesCategories = null;
    tabCache.liveCategories = null;
    tabCache.liveInitialized = false;
    tabCache.sportsInitialized = false;
    tabCache.dramaInitialized = false;
    tabCache.vodItemsByCategory.clear();
    tabCache.seriesItemsByCategory.clear();
    tabCache.liveItemsByCategory.clear();
    updateCacheSize();
    alert('Caché limpiada');
}

function clearPlaybackHistory() {
    localStorage.removeItem('iptv_history');
    alert('Historial borrado');
}

function showDownloads() {
    const view = document.getElementById("downloads-view");
    const content = document.getElementById("downloads-content");
    const favorites = getWebFavorites();
    content.innerHTML = "";
    if (!favorites.length) {
        content.innerHTML = `<div class="mx-auto flex max-w-md flex-col items-center py-16 text-center">
          <div class="mb-4 flex h-16 w-16 items-center justify-center rounded-full bg-[#1c1c1c] text-[#ff5500]"><i class="fa-solid fa-download text-2xl"></i></div>
          <p class="font-bold text-white">Tu lista está vacía</p>
          <p class="mt-2 text-sm text-zinc-400">Guarda películas o series con el corazón para tenerlas en tu lista de favoritos offline.</p>
        </div>`;
    } else {
        const grid = document.createElement("div");
        grid.id = "downloads-grid";
        grid.className = "grid grid-cols-3 gap-2.5 sm:grid-cols-4 md:grid-cols-6";
        content.appendChild(grid);
        renderPosterGrid(favorites.map(saved => saved.item), "downloads-grid", favorites[0].mode);
        if (favorites.some(saved => saved.mode !== favorites[0].mode)) {
            content.innerHTML = "";
            for (const mode of ["vod", "series"]) {
                const list = favorites.filter(saved => saved.mode === mode);
                if (!list.length) continue;
                const heading = document.createElement("h3");
                heading.className = "mb-2 mt-4 text-xs font-bold uppercase text-zinc-400";
                heading.textContent = mode === "vod" ? "Películas" : "Series";
                const sectionGrid = document.createElement("div");
                sectionGrid.id = `favorites-${mode}-grid`;
                sectionGrid.className = "grid grid-cols-3 gap-2.5 sm:grid-cols-4 md:grid-cols-6";
                content.append(heading, sectionGrid);
                renderPosterGrid(list.map(saved => saved.item), sectionGrid.id, mode);
            }
        }
    }
    view.classList.remove("hidden");
}

function checkForUpdates() {
    alert('Estás usando la versión actual');
}

function initWebSettings() {
    const engineOptions = ['Auto', 'Exo', 'MPV'];
    const decoderOptions = ['Nativo', 'HW/SW'];

    document.querySelectorAll('[data-player-section]').forEach(section => {
        const key = section.dataset.playerSection;
        const box = section.querySelector('div');
        const saved = localStorage.getItem(`player_${key}_engine`) || 'Auto';
        engineOptions.forEach(option => {
            const button = document.createElement('button');
            button.type = 'button';
            button.className = 'rounded-lg px-2 py-2 border border-zinc-700';
            button.textContent = option;
            const refresh = () => {
                box.querySelectorAll('button').forEach(b => b.classList.toggle('bg-[#ff5500]', b.textContent === option));
            };
            button.onclick = () => {
                localStorage.setItem(`player_${key}_engine`, option);
                box.querySelectorAll('button').forEach(b => b.classList.remove('bg-[#ff5500]'));
                button.classList.add('bg-[#ff5500]');
            };
            box.appendChild(button);
            if (saved === option) button.classList.add('bg-[#ff5500]');
        });
    });

    document.querySelectorAll('[data-decoder-section]').forEach(section => {
        const key = section.dataset.decoderSection;
        const box = section.querySelector('div');
        const saved = localStorage.getItem(`player_${key}_decoder`) || 'Nativo';
        decoderOptions.forEach(option => {
            const button = document.createElement('button');
            button.type = 'button';
            button.className = 'rounded-lg px-2 py-2 border border-zinc-700';
            button.textContent = option;
            button.onclick = () => {
                localStorage.setItem(`player_${key}_decoder`, option);
                box.querySelectorAll('button').forEach(b => b.classList.remove('bg-[#ff5500]'));
                button.classList.add('bg-[#ff5500]');
            };
            box.appendChild(button);
            if (saved === option) button.classList.add('bg-[#ff5500]');
        });
    });

    const pip = document.getElementById('pip-toggle');
    pip.checked = localStorage.getItem('pip_enabled') !== 'false';
    pip.onchange = () => localStorage.setItem('pip_enabled', String(pip.checked));

    const parental = document.getElementById('parental-toggle');
    parental.checked = localStorage.getItem('parental_hidden') === 'true';
    document.getElementById('parental-state').textContent = parental.checked ? 'Oculto' : 'Visible';
    parental.onchange = () => {
        localStorage.setItem('parental_hidden', String(parental.checked));
        document.getElementById('parental-state').textContent = parental.checked ? 'Oculto' : 'Visible';
    };
    updateCacheSize();
}
