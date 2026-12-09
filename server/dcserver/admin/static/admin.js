"use strict";
/* Admin tool of the Descente-Canyon app server: proposed canyons, canyons added in the app, community
   tracks, idea box, data sources, state of the server. Served under /admin/, calls /admin/api/ (relative paths). */

// Labels

const FIELDS = [
  ["nom", "Nom", "short"], ["nomComplet", "Nom complet / autres noms", "short"],
  ["pays", "Pays", "short"], ["region", "Région", "short"], ["departement", "Département / province", "short"],
  ["commune", "Commune", "short"], ["massif", "Massif", "short"], ["bassin", "Bassin", "short"], ["coursEau", "Cours d'eau", "short"],
  ["cotation", "Cotation (v4a3III)", "short"], ["altitudeDepart", "Altitude de départ (m)", "int"], ["denivele", "Dénivelé (m)", "int"],
  ["longueur", "Longueur (m)", "int"], ["cascadeMax", "Plus grande cascade (m)", "int"], ["cordeMin", "Corde minimale (m)", "int"],
  ["tempsApproche", "Approche (1h30, 45min, néant)", "short"], ["tempsDescente", "Descente (durée)", "short"],
  ["tempsRetour", "Retour (durée)", "short"], ["navette", "Navette (néant, 5.0km)", "short"],
  ["accesAval", "Accès aval", "text"], ["accesAmont", "Accès amont", "text"], ["approche", "Approche", "text"],
  ["descente", "Descente", "text"], ["retour", "Retour", "text"], ["engagement", "Engagement / échappatoires", "text"],
  ["periode", "Période", "text"], ["geologie", "Géologie", "text"], ["historique", "Historique", "text"],
  ["remarques", "Remarques", "text"], ["isForbidden", "Canyon interdit", "bool"],
];
const LABELS = Object.fromEntries(FIELDS.map(([k, l]) => [k, l]));
LABELS.points = "Points GPS";
LABELS.licence = "Licence";
LABELS.sources = "Sources";
const LICENCES = { "CC0-1.0": "CC0 (domaine public)", "CC-BY-4.0": "CC BY 4.0", "CC-BY-NC-SA-2.0-AT": "CC BY-NC-SA 2.0 AT", "CC-BY-NC-SA-3.0": "CC BY-NC-SA 3.0", "CC-BY-NC-SA-4.0": "CC BY-NC-SA 4.0" };
const ERRORS = {
  INVALID_REQUIRED: "Champ obligatoire",
  INVALID_TEXT_REQUIRED: "Il faut au moins un texte (descente, approche, remarques…)",
  INVALID_POINT_REQUIRED: "Il faut au moins un point GPS",
  INVALID_POINTS_TOO_FAR_APART: "Des points sont à plus de 30 km les uns des autres",
  INVALID_TOO_MANY_POINTS: "Trop de points (30 au plus)",
  INVALID_BAD_FORMAT: "Format refusé",
  INVALID_TOO_LONG: "Texte trop long",
  INVALID_OUT_OF_RANGE: "Valeur hors limites",
  INVALID_BAD_COORDINATES: "Coordonnées refusées",
  NOT_FOUND: "Introuvable (supprimé entre-temps ?)",
  LOCKED: "Trop de jetons faux depuis cette adresse : réessayez dans une heure (ou par le tunnel SSH)",
  BAD_TOKEN: "Jeton refusé",
  NOT_SIGNED_IN: "Session expirée : reconnectez-vous",
  ADMIN_TOKEN_NOT_SET: "DC_ADMIN_TOKEN n'est pas défini dans /srv/dc/env",
};
const POINT_TYPES = { ENTREE: "Entrée", SORTIE: "Sortie", PARKING_AVAL: "Parking aval", PARKING_AMONT: "Parking amont", POINT_REMARQUABLE: "Point remarquable", ECHAPPATOIRE: "Échappatoire" };
const POINT_COLORS = { ENTREE: "#2e7d32", SORTIE: "#c62828", PARKING_AVAL: "#1565c0", PARKING_AMONT: "#6a1b9a", POINT_REMARQUABLE: "#ef6c00", ECHAPPATOIRE: "#795548" };
const REASONS = {
  DUPLICATE: "Doublon (déjà proposé ou déjà ajouté)", EXISTS_ON_SITE: "Existe déjà sur descente-canyon.com",
  FORBIDDEN: "Canyon interdit / fiche retirée", INCOMPLETE: "Fiche trop incomplète", INCORRECT: "Informations fausses ou douteuses",
  NOT_A_CANYON: "Pas un canyon", OTHER: "Autre (préciser dans la note)", BLOCKED: "Auteur bloqué",
};
const STATUS = { PENDING: ["En attente", "blue"], APPROVED: ["Publiée", "green"], REJECTED: ["Refusée", "red"], WITHDRAWN: ["Retirée par l'auteur", ""] };
const ORIGINS = { PROPOSAL: "Proposition", ADMIN: "Modification admin", RESTORE: "Retour arrière" };
const FEEDBACK_KINDS = { BUG: ["Bug", "red"], IDEA: ["Idée", "green"], CHANGE: ["Amélioration", "blue"] };
const FEEDBACK_STATUS = { NEW: ["Nouveau", "red"], READ: ["Lu", ""], PLANNED: ["Prévu", "violet"], DONE: ["Fait", "green"], DECLINED: ["Non retenu", "amber"] };
const TECHNICAL = { appVersion: "Version de l'app", versionCode: "Code de version", android: "Android", device: "Appareil", language: "Langue" };
const ROLES = { APPROACH: "Approche", RETURN: "Retour", ESCAPE: "Échappatoire", FULL: "Sortie complète" };
const ROLE_COLORS = { APPROACH: "#1e6fd9", RETURN: "#8e44ad", ESCAPE: "#e8590c", FULL: "#2e9d4b" };
const STANDINGS = { NEW: ["Pas encore évaluée", ""], ENDORSED: ["Approuvée", "green"], DISPUTED: ["Contestée", "amber"], DISCREDITED: ["Écartée par les votes", "red"] };
const FEATURES = { communityTracks: "Traces partagées", catalogUpdates: "Mises à jour du catalogue", serverPredictions: "Estimations du serveur", canyonProposals: "Proposer un canyon", feedback: "Boîte à idées", shares: "Liens partagés" };
const REPORT_PARTS = { newReports: "nouveaux relevés", read: "pages lues", neverRead: "jamais lues", canyons: "canyons", points: "points", regulations: "réglementations" };
const MONTHS = ["janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre"];

// DOM helpers

function h(tag, attrs, ...children) {
  const el = document.createElement(tag);
  for (const [key, value] of Object.entries(attrs || {})) {
    if (value === undefined || value === null || value === false) continue;
    if (key === "class") el.className = value;
    else if (key.startsWith("on")) el.addEventListener(key.slice(2), value);
    else if (key === "value") el.value = value;
    else el.setAttribute(key, value === true ? "" : value);
  }
  add(el, ...children);
  return el;
}

/** Appends the children that are not null/false (Element.append would write "null"). */
function add(parent, ...children) {
  for (const child of children.flat(Infinity)) {
    if (child === null || child === undefined || child === false) continue;
    parent.append(child instanceof Node ? child : document.createTextNode(String(child)));
  }
  return parent;
}

const ICONS = {
  dashboard: "M3 3h7v9H3zM14 3h7v5h-7zM14 12h7v9h-7zM3 16h7v5H3z",
  inbox: "M22 12h-6l-2 3h-4l-2-3H2M5.45 5.11 2 12v6a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2v-6l-3.45-6.89A2 2 0 0 0 16.76 4H7.24a2 2 0 0 0-1.79 1.11z",
  mountain: "m8 3 4 8 5-5 5 15H2L8 3z",
  route: "M3 19a3 3 0 1 0 6 0a3 3 0 1 0-6 0M9 19h8.5a3.5 3.5 0 0 0 0-7h-11a3.5 3.5 0 0 1 0-7H15M15 5a3 3 0 1 0 6 0a3 3 0 1 0-6 0",
  message: "M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z",
  server: "M4 2h16a2 2 0 0 1 2 2v4a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2zM4 14h16a2 2 0 0 1 2 2v4a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2v-4a2 2 0 0 1 2-2zM6 6h.01M6 18h.01",
  logout: "M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4M16 17l5-5-5-5M21 12H9",
  back: "M19 12H5M12 19l-7-7 7-7",
  download: "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4M7 10l5 5 5-5M12 15V3",
  external: "M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6M15 3h6v6M10 14 21 3",
  plus: "M12 5v14M5 12h14",
  pulse: "M22 12h-4l-3 9L9 3l-3 9H2",
  refresh: "M21 12a9 9 0 1 1-3-6.7L21 8M21 3v5h-5",
  search: "M11 19a8 8 0 1 0 0-16 8 8 0 0 0 0 16zM21 21l-4.35-4.35",
  check: "M20 6 9 17l-5-5",
  x: "M18 6 6 18M6 6l12 12",
  trash: "M3 6h18M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2M19 6l-1 14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2L5 6",
  ban: "M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20zM4.93 4.93l14.14 14.14",
};

function icon(name) {
  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  svg.setAttribute("viewBox", "0 0 24 24");
  svg.setAttribute("class", "icon");
  svg.setAttribute("aria-hidden", "true");
  const path = document.createElementNS("http://www.w3.org/2000/svg", "path");
  path.setAttribute("d", ICONS[name]);
  svg.append(path);
  return svg;
}

function tag(label, color) { return h("span", { class: "tag" + (color ? " " + color : "") }, label); }
function labelled(map, key) { const entry = map[key]; return entry ? tag(entry[0], entry[1]) : tag(key || "?"); }
function button(label, onclick, cls = "btn", iconName = null, attrs = {}) {
  return h("button", { type: "button", class: cls, onclick, ...attrs }, iconName ? icon(iconName) : null, label);
}

let toastBox = null;
function toast(text, kind = "") {
  if (!toastBox) { toastBox = h("div", { class: "toast-box", role: "status", "aria-live": "polite" }); document.body.append(toastBox); }
  const el = h("div", { class: "toast " + kind }, text);
  toastBox.append(el);
  setTimeout(() => el.remove(), kind === "error" ? 6000 : 3500);
}
function fail(error) { toast(error.message || String(error), "error"); }

// API

class ApiError extends Error {
  constructor(message, status, code) { super(message); this.status = status; this.code = code; }
}

async function api(method, path, body) {
  let response;
  try {
    response = await fetch("api/" + path, {
      method,
      credentials: "same-origin",
      headers: { "X-DC-Admin": "1", ...(body !== undefined ? { "Content-Type": "application/json" } : {}) },
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
  } catch (e) {
    throw new ApiError("Serveur injoignable", 0, "NETWORK");
  }
  if (response.status === 204) return null;
  const data = await response.json().catch(() => ({}));
  if (!response.ok) {
    const field = data.field ? " (" + (LABELS[data.field] || data.field) + ")" : "";
    const hint = data.error === "INVALID_REQUIRED" && data.field === "pays" ? " : aucun canyon à moins de 25 km pour le déduire du point" : "";
    // A path parameter FastAPI cannot read (a canyon number that is not one) answers 422 without a code.
    const code = data.error || (response.status === 404 || (response.status === 422 && data.detail) ? "NOT_FOUND" : null);
    const error = new ApiError((ERRORS[code] || code || "Erreur HTTP " + response.status) + field + hint, response.status, code);
    if (response.status === 401 && path !== "login") { signedOut(); }
    throw error;
  }
  return data;
}

async function download(path, fallbackName) {
  const response = await fetch("api/" + path, { credentials: "same-origin", headers: { "X-DC-Admin": "1" } });
  if (!response.ok) throw new ApiError("Téléchargement refusé (HTTP " + response.status + ")", response.status);
  const name = /filename="([^"]+)"/.exec(response.headers.get("content-disposition") || "")?.[1] || fallbackName;
  const url = URL.createObjectURL(await response.blob());
  const link = h("a", { href: url, download: name });
  document.body.append(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10000);
}

// Formatting

const RELATIVE = new Intl.RelativeTimeFormat("fr", { numeric: "auto" });
function date(value) { return value ? new Date(value).toLocaleString("fr-FR", { dateStyle: "short", timeStyle: "short" }) : ""; }
function day(value) { return value ? new Date(value).toLocaleDateString("fr-FR", { dateStyle: "medium" }) : ""; }
function ago(value) {
  if (!value) return "";
  const seconds = (new Date(value).getTime() - Date.now()) / 1000;
  const abs = Math.abs(seconds);
  if (abs < 60) return "à l'instant";
  if (abs < 3600) return RELATIVE.format(Math.round(seconds / 60), "minute");
  if (abs < 86400) return RELATIVE.format(Math.round(seconds / 3600), "hour");
  if (abs < 7 * 86400) return RELATIVE.format(Math.round(seconds / 86400), "day");
  return day(value);
}
function hoursSince(value) { return value ? (Date.now() - new Date(value).getTime()) / 3600000 : Infinity; }
function km(meters) { return meters === null || meters === undefined ? "—" : meters >= 1000 ? (meters / 1000).toFixed(1).replace(".", ",") + " km" : meters + " m"; }
function bytes(n) {
  if (n === null || n === undefined) return "—";
  const units = ["o", "Ko", "Mo", "Go", "To"];
  let i = 0;
  while (n >= 1024 && i < units.length - 1) { n /= 1024; i++; }
  return (i ? n.toFixed(1).replace(".", ",") : n) + " " + units[i];
}
function plural(n, one, many) { return `${n} ${n > 1 ? many : one}`; }
function month(value) { if (!value) return "—"; const [y, m] = value.split("-"); return MONTHS[Number(m) - 1] ? `${MONTHS[Number(m) - 1]} ${y}` : value; }
function sourceLine(s) { return `${s.name} (${LICENCES[s.licence] || s.licence}) ${s.url}${s.authors ? " · auteurs : " + s.authors.join(", ") : ""}${s.changes ? " · " + s.changes : ""}`; }
function display(field, value) {
  if (value === undefined || value === null || value === "") return "—";
  if (field === "points") return value.map(p => `${POINT_TYPES[p.type] || p.type} ${p.latitude.toFixed(5)}, ${p.longitude.toFixed(5)}${p.title ? " (" + p.title + ")" : ""}`).join("\n");
  if (field === "sources") return value.map(sourceLine).join("\n");
  if (field === "licence") return LICENCES[value] || value;
  if (value === true) return "oui";
  return String(value);
}

// State

const state = {
  status: null,
  el: null,
  split: null,
  maps: [],
  renderSeq: 0,
  dirty: false,
  hash: location.hash,
  prefs: { proposals: "PENDING", canyons: "ALL", feedback: "OPEN", feedbackKind: "", trackDays: 30, trackStanding: "", trackRole: "", trackCanyon: null },
};
try { Object.assign(state.prefs, JSON.parse(localStorage.getItem("dc-admin-prefs") || "{}")); } catch (e) { /* defaults */ }
function savePrefs() { try { localStorage.setItem("dc-admin-prefs", JSON.stringify(state.prefs)); } catch (e) { /* kept in memory */ } }
function markDirty() { state.dirty = true; }

function destroyMaps() {
  for (const map of state.maps) { try { map.remove(); } catch (e) { /* already gone */ } }
  state.maps = [];
}

// Sign-in

function renderLogin(message) {
  destroyMaps();
  state.el = null;
  state.split = null;
  const root = document.getElementById("app");
  const input = h("input", { type: "password", name: "password", autocomplete: "current-password", required: true, autofocus: true, spellcheck: "false" });
  const error = h("div", { class: "error", role: "alert" }, message || "");
  const submit = h("button", { class: "btn primary", type: "submit" }, "Se connecter");
  const form = h("form", {
    onsubmit: async event => {
      event.preventDefault();
      submit.disabled = true;
      error.textContent = "";
      try {
        await api("POST", "login", { token: input.value.trim() });
        input.value = "";
        await boot();
      } catch (e) {
        error.textContent = e.message;
        submit.disabled = false;
        input.select();
      }
    },
  },
    // A user name lets password managers file the token.
    h("input", { type: "text", name: "username", autocomplete: "username", value: "admin", class: "sr-only", tabindex: "-1", "aria-hidden": "true" }),
    h("label", {}, "Jeton d'administration (DC_ADMIN_TOKEN)", input),
    error, submit,
    h("p", { class: "meta" }, "La session reste ouverte 30 jours sur ce navigateur (7 jours sans utilisation)."));
  root.replaceChildren(h("div", { class: "login-wrap" }, h("div", { class: "login" }, brand(), form)));
  input.focus();
}

function signedOut() {
  if (!state.el) return;
  state.dirty = false;
  renderLogin("Session expirée : reconnectez-vous.");
}

function brand() {
  return h("div", { class: "brand" }, h("span", { class: "brand-mark" }, "DC"), h("div", {}, "Administration", h("small", {}, location.host)));
}

// Shell

const SECTIONS = [
  { id: "dashboard", label: "Tableau de bord", short: "Accueil", icon: "dashboard" },
  { id: "proposals", label: "Propositions", icon: "inbox", badge: s => s.pendingProposals, hot: true },
  { id: "canyons", label: "Canyons ajoutés", short: "Canyons", icon: "mountain" },
  { id: "tracks", label: "Traces", icon: "route", badge: s => s.recentTracks, title: "Traces envoyées ces 7 derniers jours" },
  { id: "feedback", label: "Retours", icon: "message", badge: s => s.newFeedback, hot: true, title: "Retours nouveaux" },
  { id: "sources", label: "Sources", icon: "pulse", badge: s => s.sourceAlerts, hot: true, title: "Alertes sur les sources de données" },
  { id: "server", label: "Serveur", icon: "server" },
];

function renderShell() {
  const menu = h("nav", { class: "menu", "aria-label": "Sections" });
  const foot = h("div", { class: "side-foot" });
  const main = h("main", { class: "main" });
  for (const section of SECTIONS) {
    const badge = h("span", { class: "badge", hidden: true, title: section.title || null });
    const link = h("a", { class: "menu-item", href: "#/" + section.id }, icon(section.icon),
      h("span", { class: "label" }, h("span", { class: "long" }, section.label), h("span", { class: "short" }, section.short || section.label)), badge);
    section.link = link;
    section.badgeEl = badge;
    menu.append(link);
  }
  document.getElementById("app").replaceChildren(h("div", { class: "shell" }, h("aside", { class: "side" }, brand(), menu, foot), main));
  state.el = { menu, foot, main };
  updateBadges();
}

function updateBadges() {
  if (!state.el) return;
  const s = state.status || {};
  let alerts = 0;
  for (const section of SECTIONS) {
    if (!section.badge) continue;
    const value = section.badge(s) || 0;
    section.badgeEl.hidden = !value;
    section.badgeEl.textContent = value;
    section.badgeEl.classList.toggle("hot", !!section.hot && value > 0);
    if (section.hot) alerts += value;
  }
  document.title = (alerts ? `(${alerts}) ` : "") + "Admin Descente-Canyon";
  const job = s.lastCatalogJob;
  state.el.foot.replaceChildren(
    h("div", {}, h("span", { class: "dot", style: `background:var(--${s.publicationUpToDate ? "ok" : "warn"})` }), s.publicationUpToDate ? "Catalogue à jour" : "Publication dans ≤ 10 min"),
    job ? h("div", {}, `Catalogue : ${ago(job.finishedAt)}${job.aborted ? " (arrêté)" : ""}`) : null,
    button("Se déconnecter", logout, "btn small", "logout"));
}

async function refreshStatus() {
  try { state.status = await api("GET", "status"); updateBadges(); } catch (e) { if (e.status !== 401) console.warn(e); }
}

async function logout() {
  if (state.dirty && !confirm("Des modifications ne sont pas enregistrées. Se déconnecter quand même ?")) return;
  state.dirty = false;
  try { await api("POST", "logout"); } catch (e) { /* signed out anyway */ }
  renderLogin("Déconnecté.");
}

// Routing

function parseHash() {
  const parts = location.hash.replace(/^#\/?/, "").split("/").map(decodeURIComponent);
  const section = SECTIONS.some(s => s.id === parts[0]) ? parts[0] : "dashboard";
  return { section, id: parts[1] || null };
}

function go(section, id) {
  const hash = "#/" + section + (id !== null && id !== undefined ? "/" + encodeURIComponent(id) : "");
  if (location.hash === hash) route();
  else location.hash = hash;
}

window.addEventListener("hashchange", () => {
  if (!state.el) return;
  if (state.dirty && !confirm("Des modifications ne sont pas enregistrées. Quitter quand même ?")) {
    history.replaceState(null, "", state.hash || "#/dashboard");
    return;
  }
  state.dirty = false;
  state.hash = location.hash;
  route();
});
window.addEventListener("beforeunload", event => { if (state.dirty) { event.preventDefault(); event.returnValue = ""; } });

async function route() {
  if (!state.el) return;
  const { section, id } = parseHash();
  state.hash = location.hash;
  for (const s of SECTIONS) {
    s.link.classList.toggle("active", s.id === section);
    // On a phone the menu scrolls sideways: keep the current section in sight.
    if (s.id === section) s.link.scrollIntoView({ block: "nearest", inline: "nearest" });
  }
  const pages = { dashboard: dashboardPage, sources: sourcesPage, server: serverPage };
  if (pages[section]) {
    state.split = null;
    destroyMaps();
    const seq = ++state.renderSeq;
    const page = h("div", { class: "page" });
    state.el.main.replaceChildren(page);
    try {
      const content = await pages[section](id);
      if (seq !== state.renderSeq) return;
      page.replaceChildren(h("div", { class: "page-inner" }, content));
    } catch (e) {
      if (seq === state.renderSeq) page.replaceChildren(h("div", { class: "notice danger" }, e.message));
    }
    return;
  }
  const split = ensureSplit(section);
  if (!split.loaded) await loadList();
  await renderDetail(id);
}

// List and detail

function ensureSplit(section) {
  if (state.split && state.split.section === section) return state.split;
  destroyMaps();
  const view = VIEWS[section];
  const head = h("div", { class: "pane-head" });
  const list = h("div", { class: "list", role: "list" });
  const detail = h("div", { class: "detail" });
  const actionbar = h("div", { class: "actionbar", hidden: true });
  const root = h("div", { class: "split" }, h("section", { class: "list-pane", "aria-label": view.title }, head, list), h("section", { class: "detail-pane" }, detail, actionbar));
  state.el.main.replaceChildren(root);
  const split = { section, view, root, head, list, detail, actionbar, data: [], visible: [], query: "", loaded: false, id: null };
  state.split = split;
  const count = h("span", { class: "count" });
  let searchTimer = null;
  const search = h("input", {
    type: "search", placeholder: view.searchHint || "Rechercher", "aria-label": "Rechercher",
    oninput: e => {
      split.query = e.target.value;
      renderList();
      // The tracks' map shows the list as filtered.
      clearTimeout(searchTimer);
      if (!split.id) searchTimer = setTimeout(() => { if (state.split === split && !split.id) renderDetail(null); }, 350);
    },
  });
  split.count = count;
  split.search = search;
  add(head,
    h("div", { class: "pane-title" }, h("h1", {}, view.title), count,
      button("", () => reload(), "btn icon-only small", "refresh", { title: "Actualiser", "aria-label": "Actualiser" }),
      view.headAction ? view.headAction() : null),
    view.filters ? view.filters(() => { savePrefs(); reload(); }) : null,
    h("div", { class: "search" }, icon("search"), search));
  return split;
}

async function loadList() {
  const split = state.split;
  try {
    const data = await split.view.load();
    if (split !== state.split) return;
    split.data = data;
    split.loaded = true;
  } catch (e) {
    if (split !== state.split) return;
    split.data = [];
    split.loaded = true;
    fail(e);
  }
  renderList();
}

async function reload(nextId) {
  const split = state.split;
  if (!split) return;
  split.loaded = false;
  await Promise.all([loadList(), refreshStatus()]);
  if (nextId !== undefined) go(split.section, nextId);
  else if (!split.id) await renderDetail(null);
}

function renderList() {
  const split = state.split;
  const { view } = split;
  const query = split.query.trim().toLowerCase();
  split.visible = split.data.filter(item => !query || view.text(item).toLowerCase().includes(query));
  split.count.textContent = split.loaded ? (split.visible.length === split.data.length ? String(split.data.length) : `${split.visible.length} / ${split.data.length}`) : "…";
  const rows = split.visible.map(item => {
    const id = String(view.key(item));
    const el = view.item(item);
    el.classList.add("item");
    el.setAttribute("href", `#/${split.section}/${encodeURIComponent(id)}`);
    el.setAttribute("role", "listitem");
    el.dataset.id = id;
    if (id === split.id) { el.classList.add("active"); el.setAttribute("aria-current", "true"); }
    return el;
  });
  split.list.replaceChildren(...rows);
  if (!rows.length) split.list.append(h("div", { class: "empty" }, split.loaded ? (query ? "Aucun résultat." : view.empty) : "Chargement…"));
}

function markActive(id) {
  for (const el of state.split.list.querySelectorAll(".item")) {
    const on = el.dataset.id === String(id);
    el.classList.toggle("active", on);
    if (on) { el.setAttribute("aria-current", "true"); el.scrollIntoView({ block: "nearest" }); } else el.removeAttribute("aria-current");
  }
}

/** The item after [id] in the list as shown (to go on after a decision), else the one before. */
function neighbourOf(id) {
  const visible = state.split.visible.map(item => String(state.split.view.key(item)));
  const index = visible.indexOf(String(id));
  if (index < 0) return null;
  return visible[index + 1] ?? visible[index - 1] ?? null;
}

async function renderDetail(id) {
  const split = state.split;
  const seq = ++state.renderSeq;
  split.id = id;
  split.root.classList.toggle("has-detail", !!id);
  markActive(id);
  destroyMaps();
  const inner = h("div", { class: "detail-inner" });
  if (id) inner.append(h("a", { class: "btn small back", href: "#/" + split.section }, icon("back"), "Liste"));
  split.detail.replaceChildren(inner);
  split.detail.scrollTop = 0;
  split.actionbar.hidden = true;
  split.actionbar.replaceChildren();
  let result;
  try {
    result = id ? await split.view.detail(id) : await split.view.placeholder();
  } catch (e) {
    if (seq === state.renderSeq) inner.append(h("div", { class: "notice danger" }, e.message));
    return;
  }
  if (seq !== state.renderSeq || split !== state.split) return;
  add(inner, result.content);
  if (result.actions && result.actions.length) { add(split.actionbar, result.actions); split.actionbar.hidden = false; }
  if (result.after) result.after();
}

// Keyboard: j / k next and previous item, / search, Escape back to the list.
document.addEventListener("keydown", event => {
  const target = event.target;
  if (!state.split || event.ctrlKey || event.metaKey || event.altKey) return;
  if (target instanceof HTMLInputElement || target instanceof HTMLTextAreaElement || target instanceof HTMLSelectElement) {
    if (event.key === "Escape") target.blur();
    return;
  }
  const visible = state.split.visible.map(item => String(state.split.view.key(item)));
  const index = visible.indexOf(String(state.split.id));
  if (event.key === "j" || event.key === "k") {
    const next = visible[event.key === "j" ? (index < 0 ? 0 : index + 1) : index - 1];
    if (next !== undefined) { event.preventDefault(); go(state.split.section, next); }
  } else if (event.key === "/") {
    event.preventDefault();
    state.split.search.focus();
  } else if (event.key === "Escape" && state.split.id) {
    go(state.split.section, null);
  }
});

function segmented(options, value, onchange) {
  const box = h("div", { class: "segmented", role: "group" });
  for (const [key, label] of options) {
    box.append(h("button", { type: "button", class: String(key) === String(value) ? "on" : "", "aria-pressed": String(String(key) === String(value)), onclick: () => onchange(key) }, label));
  }
  return box;
}

function chips(options, value, onchange) {
  return h("div", { class: "filters" }, options.map(([key, label]) =>
    h("button", { type: "button", class: "chip-filter" + (key === value ? " on" : ""), "aria-pressed": String(key === value), onclick: () => onchange(key) }, label)));
}

function rerenderFilters() {
  const split = state.split;
  const old = split.head.querySelector(".filters-slot");
  if (old && split.view.filters) old.replaceWith(split.view.filters(() => { savePrefs(); reload(); }));
}

// Sheet form

function sheetForm(content, changed) {
  const inputs = {};
  const form = h("div", { class: "form", oninput: markDirty, onchange: markDirty });
  for (const [key, label, kind] of FIELDS) {
    const value = content[key];
    let input;
    if (kind === "text") input = h("textarea", { rows: key === "descente" ? 8 : 3 }, value || "");
    else if (kind === "bool") input = h("input", { type: "checkbox" });
    else input = h("input", { type: kind === "int" ? "number" : "text", value: value ?? "", inputmode: kind === "int" ? "numeric" : null });
    if (kind === "bool") input.checked = !!value;
    inputs[key] = input;
    form.append(h("label", { class: [kind === "text" ? "wide" : "", kind === "bool" ? "checkbox wide" : "", changed && changed.has(key) ? "changed" : ""].join(" ") }, h("span", {}, label), input));
  }
  const points = (content.points || []).map(p => ({ ...p }));
  const pointsBox = h("div", { class: "points" });
  // Licence and sources of a sheet taken from another database: shown, kept as they are.
  const attribution = content.sources && content.sources.length
    ? h("div", { class: "meta" }, h("h3", {}, "Licence et sources"),
        h("p", {}, "Licence de la fiche : " + (LICENCES[content.licence || "CC0-1.0"] || content.licence)),
        content.sources.map(src => h("p", {}, h("a", { href: src.url, target: "_blank", rel: "noopener noreferrer" }, src.name), " — " + sourceLine(src).slice(src.name.length + 1))))
    : null;
  const sheet = { points, map: null, editable: false, onPointsChanged: () => {} };
  sheet.form = h("div", {}, form, attribution, h("h3", {}, "Points GPS" + (changed && changed.has("points") ? " • modifiés" : "")), pointsBox);
  function changedPoints() { markDirty(); sheet.onPointsChanged(); }
  function renderPoints() {
    const rows = points.map((p, index) => h("tr", {},
      h("td", {}, (() => { const select = h("select", { "aria-label": "Type", onchange: e => { p.type = e.target.value; changedPoints(); } }, Object.entries(POINT_TYPES).map(([k, l]) => h("option", { value: k }, l))); select.value = p.type; return select; })()),
      h("td", {}, h("input", { value: p.latitude, inputmode: "decimal", "aria-label": "Latitude", onchange: e => { p.latitude = parseFloat(e.target.value.replace(",", ".")); changedPoints(); } })),
      h("td", {}, h("input", { value: p.longitude, inputmode: "decimal", "aria-label": "Longitude", onchange: e => { p.longitude = parseFloat(e.target.value.replace(",", ".")); changedPoints(); } })),
      h("td", {}, h("input", { value: p.title || "", placeholder: "titre", "aria-label": "Titre", onchange: e => { p.title = e.target.value; markDirty(); } })),
      h("td", {}, button("", () => { points.splice(index, 1); renderPoints(); changedPoints(); }, "btn icon-only small", "x", { title: "Retirer ce point", "aria-label": "Retirer ce point" }))));
    pointsBox.replaceChildren(
      h("table", {}, h("tr", {}, h("th", {}, "Type"), h("th", {}, "Latitude"), h("th", {}, "Longitude"), h("th", {}, "Titre"), h("th", {})), rows),
      h("div", { class: "filters", style: "margin-top:8px" },
        button("Point au centre de la carte", () => {
          const c = sheet.map ? sheet.map.getCenter() : { lat: 45, lng: 6 };
          points.push({ type: points.length ? "SORTIE" : "ENTREE", latitude: +c.lat.toFixed(6), longitude: +c.lng.toFixed(6) });
          renderPoints();
          changedPoints();
        }, "btn small", "plus")));
  }
  sheet.renderPoints = renderPoints;
  renderPoints();
  sheet.value = () => {
    const result = {};
    for (const [key, , kind] of FIELDS) {
      const input = inputs[key];
      if (kind === "bool") { if (input.checked) result[key] = true; continue; }
      const raw = input.value.trim();
      if (raw === "") continue;
      result[key] = kind === "int" ? Number(raw) : input.value;
    }
    result.points = points.map(p => { const point = { type: p.type, latitude: Number(p.latitude), longitude: Number(p.longitude) }; if (p.title && p.title.trim()) point.title = p.title.trim(); return point; });
    if (content.licence) result.licence = content.licence;
    if (content.sources) result.sources = content.sources;
    return result;
  };
  return sheet;
}

// Maps

function newMap(container) {
  if (!window.L) { container.replaceChildren(h("div", { class: "notice warn" }, "Carte indisponible (Leaflet n'a pas pu être chargé depuis unpkg.com).")); return null; }
  const map = L.map(container);
  const topo = L.tileLayer("https://{s}.tile.opentopomap.org/{z}/{x}/{y}.png", { maxZoom: 17, attribution: "© OpenTopoMap (CC-BY-SA), © OpenStreetMap" });
  const ign = L.tileLayer("https://data.geopf.fr/wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=GEOGRAPHICALGRIDSYSTEMS.PLANIGNV2&STYLE=normal&TILEMATRIXSET=PM&FORMAT=image/png&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}", { maxZoom: 19, attribution: "© IGN" });
  const osm = L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", { maxZoom: 19, attribution: "© OpenStreetMap" });
  let base = "OpenTopoMap";
  try { base = localStorage.getItem("dc-admin-base") || base; } catch (e) { /* default */ }
  const layers = { "OpenTopoMap": topo, "IGN Plan": ign, "OpenStreetMap": osm };
  (layers[base] || topo).addTo(map);
  L.control.layers(layers).addTo(map);
  L.control.scale({ imperial: false }).addTo(map);
  map.on("baselayerchange", e => { try { localStorage.setItem("dc-admin-base", e.name); } catch (err) { /* not kept */ } });
  state.maps.push(map);
  return map;
}

function tip(text) { return h("span", {}, text); }

function buildSheetMap(container, sheet, nearby) {
  const map = newMap(container);
  if (!map) return null;
  sheet.map = map;
  const nearbyLayer = L.layerGroup().addTo(map);
  const pointLayer = L.layerGroup().addTo(map);
  for (const c of nearby || []) {
    const color = c.forbidden ? "#d32f2f" : c.app ? "#2e7d32" : "#1f6feb";
    for (const [lat, lon] of c.points) {
      L.circleMarker([lat, lon], { radius: 6, color, weight: 2, fillOpacity: .35 }).bindTooltip(tip(`${c.name} (#${c.id})${c.forbidden ? " — INTERDIT" : ""}`)).addTo(nearbyLayer);
    }
  }
  function drawPoints() {
    pointLayer.clearLayers();
    sheet.points.forEach(p => {
      if (!isFinite(p.latitude) || !isFinite(p.longitude)) return;
      const marker = L.marker([p.latitude, p.longitude], { draggable: !!sheet.editable, icon: L.divIcon({ className: "", html: `<span class="dot" style="width:16px;height:16px;border:2px solid #fff;box-shadow:0 0 0 1px rgba(0,0,0,.35);background:${POINT_COLORS[p.type] || "#555"}"></span>`, iconSize: [16, 16], iconAnchor: [8, 8] }) });
      marker.bindTooltip(tip((POINT_TYPES[p.type] || p.type) + (p.title ? " — " + p.title : "")));
      marker.on("dragend", () => { const ll = marker.getLatLng(); p.latitude = +ll.lat.toFixed(6); p.longitude = +ll.lng.toFixed(6); markDirty(); sheet.renderPoints(); });
      marker.addTo(pointLayer);
    });
  }
  sheet.onPointsChanged = drawPoints;
  drawPoints();
  const own = sheet.points.filter(p => isFinite(p.latitude) && isFinite(p.longitude)).map(p => [p.latitude, p.longitude]);
  const all = [...own, ...(nearby || []).flatMap(c => c.points)];
  if (own.length) map.fitBounds(L.latLngBounds(own).pad(0.6), { maxZoom: 15 });
  else if (all.length) map.fitBounds(L.latLngBounds(all).pad(0.2));
  else map.setView([44.5, 5.5], 7);
  return map;
}

function legend() {
  return h("div", { class: "legend" },
    Object.entries(POINT_TYPES).map(([k, l]) => h("span", {}, h("span", { class: "dot", style: `background:${POINT_COLORS[k]}` }), l)),
    h("span", {}, h("span", { class: "dot", style: "background:#1f6feb" }), "canyon du site"),
    h("span", {}, h("span", { class: "dot", style: "background:#2e7d32" }), "canyon ajouté"),
    h("span", {}, h("span", { class: "dot", style: "background:#d32f2f" }), "interdit"));
}

function roleLegend() {
  return h("div", { class: "legend" }, Object.entries(ROLES).map(([k, l]) => h("span", {}, h("span", { class: "line-key", style: `background:${ROLE_COLORS[k]}` }), l)));
}

function latLngs(segments) { return segments.map(segment => segment.map(([lon, lat]) => [lat, lon])); }

function nearbyNotices(nearby) {
  const notices = [];
  for (const c of nearby.filter(c => c.forbidden && c.distanceM < 3000)) notices.push(h("div", { class: "notice danger" }, `Canyon interdit à ${c.distanceM} m : ${c.name} (#${c.id}). Vérifiez qu'il ne s'agit pas de lui.`));
  for (const c of nearby.filter(c => !c.forbidden && c.distanceM < 800)) notices.push(h("div", { class: "notice warn" }, `Existe peut-être déjà : ${c.name} (#${c.id}${c.app ? ", ajouté dans l'app" : ""}) à ${c.distanceM} m.`));
  return notices;
}

function nearbyTable(nearby) {
  if (!nearby.length) return h("p", { class: "meta" }, "Aucun canyon du catalogue à moins de 5 km.");
  return h("table", {}, h("tr", {}, h("th", {}, "Canyon proche"), h("th", {}, "Distance"), h("th", {})),
    nearby.slice(0, 12).map(c => h("tr", {}, h("td", {}, `${c.name} (#${c.id})`), h("td", {}, `${c.distanceM} m`), h("td", {}, c.forbidden ? tag("interdit", "red") : c.app ? tag("ajouté", "green") : "site"))));
}

function diffTable(changes) {
  if (!changes || !changes.length) return h("p", { class: "meta" }, "Aucune différence.");
  return h("table", {}, h("tr", {}, h("th", {}, "Champ"), h("th", {}, "Avant"), h("th", {}, "Après")),
    changes.map(c => h("tr", {}, h("td", {}, LABELS[c.field] || c.field), h("td", { class: "before" }, display(c.field, c.before)), h("td", { class: "after" }, display(c.field, c.after)))));
}

function placeholder(text) { return { content: [h("div", { class: "empty" }, text)] }; }
function keysHint() { return h("p", { class: "meta" }, h("span", { class: "kbd" }, "j"), " / ", h("span", { class: "kbd" }, "k"), " élément suivant / précédent · ", h("span", { class: "kbd" }, "/"), " rechercher · ", h("span", { class: "kbd" }, "Échap"), " revenir à la liste"); }

async function act(work, success, next) {
  try {
    const result = await work();
    state.dirty = false;
    if (success) toast(typeof success === "function" ? success(result) : success);
    await reload(next);
    return result;
  } catch (e) { fail(e); return null; }
}

// Proposals

const proposalsView = {
  title: "Propositions",
  searchHint: "Nom, numéro de canyon",
  empty: "Rien à relire.",
  key: p => p.id,
  text: p => `${p.name || ""} ${p.canyonId || ""} ${p.author || ""}`,
  load: () => api("GET", "proposals?status=" + state.prefs.proposals),
  filters: changed => h("div", { class: "filters-slot" }, segmented([["PENDING", "À relire"], ["DECIDED", "Décidées"]], state.prefs.proposals, value => { state.prefs.proposals = value; rerenderFilters(); changed(); })),
  item: p => h("a", {},
    h("div", { class: "row1" }, h("span", { class: "title" }, p.name || "(sans nom)"), h("span", { class: "when" }, ago(p.decidedAt || p.createdAt))),
    h("div", { class: "row2" },
      p.kind === "NEW" ? tag("Nouveau canyon", "blue") : tag(`Modification #${p.canyonId}`, "violet"),
      p.status !== "PENDING" ? labelled(STATUS, p.status) : null,
      p.kind === "EDIT" && p.currentRevision && p.baseRevision !== p.currentRevision ? tag("version dépassée", "amber") : null)),
  placeholder: async () => placeholder(state.split.data.length ? "Choisissez une proposition." : state.prefs.proposals === "PENDING" ? "Rien à relire." : "Aucune décision."),
  async detail(id) {
    const p = await api("GET", "proposals/" + encodeURIComponent(id));
    const pending = p.status === "PENDING";
    const changed = new Set((p.changes || []).map(c => c.field));
    const sheet = sheetForm(p.content, p.kind === "EDIT" ? changed : null);
    sheet.editable = pending;
    const counts = p.authorStats.counts || {};
    const mapBox = h("div", { class: "map tall" });
    const content = [
      h("div", { class: "head" }, h("h2", {}, p.name || "(sans nom)"),
        p.kind === "NEW" ? tag("Nouveau canyon", "blue") : tag(`Modification du canyon #${p.canyonId}`, "violet"), labelled(STATUS, p.status)),
      h("div", { class: "meta-line" },
        h("span", {}, `Envoyée ${ago(p.createdAt)} (${date(p.createdAt)})`),
        h("span", {}, `Auteur ${p.author}… : ${counts.APPROVED || 0} publiée(s), ${counts.REJECTED || 0} refusée(s), ${counts.PENDING || 0} en attente`),
        p.authorStats.blocked ? tag("auteur bloqué", "red") : null,
        pending ? h("a", { href: "#", class: "danger-link", onclick: event => {
          event.preventDefault();
          if (!confirm("Bloquer cet auteur ? Ses propositions en attente sont refusées et les suivantes le seront aussi (ses retours aussi).")) return;
          const n = neighbourOf(id);
          act(() => api("POST", `proposals/${encodeURIComponent(id)}/block`), r => `Auteur bloqué (${r.rejected} proposition(s) refusée(s)).`, n);
        } }, "bloquer l'auteur") : null,
        p.authorStats.authorsOnSameNetwork > 2 ? tag(`${p.authorStats.authorsOnSameNetwork} auteurs sur ce réseau`, "amber") : null),
      !pending ? h("div", { class: "notice info" }, `${STATUS[p.status][0]} le ${date(p.decidedAt)}${p.reason ? " — " + (REASONS[p.reason] || p.reason) : ""}${p.note ? " — « " + p.note + " »" : ""}`) : null,
      nearbyNotices(p.nearby || []),
      (p.nearbyProposals || []).map(o => h("div", { class: "notice warn" }, `Autre proposition à ${o.distanceM} m : ${o.name} (${STATUS[o.status][0]}, ${date(o.createdAt)})`)),
      p.kind === "EDIT" && p.baseRevision !== p.currentRevision ? h("div", { class: "notice warn" }, `Écrite sur la version ${p.baseRevision} ; la version ${p.currentRevision} a été publiée depuis. Publier remplace la version actuelle par cette fiche (comparaison ci-dessous).`) : null,
      p.kind === "EDIT" && p.canyonStatus === "HIDDEN" ? h("div", { class: "notice warn" }, "Ce canyon est masqué de l'application.") : null,
    ];
    if (p.kind === "EDIT") {
      content.push(h("h3", {}, "Changements proposés"), diffTable(p.changes));
      if (p.baseRevision !== p.currentRevision) content.push(h("h3", {}, "Différences avec la version actuelle"), diffTable(p.diffWithCurrent));
    }
    content.push(h("div", { class: "grid-2" },
      h("div", {}, h("h3", {}, pending ? "Fiche (corrigeable avant publication)" : "Fiche proposée"), sheet.form),
      h("div", {}, h("div", { class: "sticky-map" }, h("h3", {}, "Carte"), mapBox, legend(), h("h3", {}, "Canyons proches"), nearbyTable(p.nearby || [])))));
    if (p.canyonId && p.status === "APPROVED") content.push(h("p", {}, h("a", { href: "#/canyons/" + p.canyonId }, `Voir le canyon #${p.canyonId}`)));
    content.push(keysHint());
    let actions = [];
    if (pending) {
      const note = h("input", { class: "grow", placeholder: "Note visible par l'auteur (facultative)", "aria-label": "Note" });
      const reason = h("select", { "aria-label": "Motif du refus" }, (state.status?.rejectionReasons || Object.keys(REASONS)).map(r => h("option", { value: r }, REASONS[r] || r)));
      const next = () => neighbourOf(id);
      actions = [
        note,
        button("Publier", () => { const n = next(); act(() => api("POST", `proposals/${encodeURIComponent(id)}/approve`, { content: sheet.value(), note: note.value || null }), c => `Publié : #${c.id} v${c.revision}. Dans l'app sous 10 min.`, n); }, "btn primary", "check"),
        h("span", { class: "sep" }),
        reason,
        button("Refuser", () => { const n = next(); act(() => api("POST", `proposals/${encodeURIComponent(id)}/reject`, { reason: reason.value, note: note.value || null }), "Proposition refusée.", n); }, "btn danger", "x"),
      ];
    } else if (p.authorStats.blocked) {
      actions = [button("Débloquer l'auteur", () => act(() => api("POST", `proposals/${encodeURIComponent(id)}/unblock`), "Auteur débloqué.", id), "btn")];
    }
    return { content, actions, after: () => buildSheetMap(mapBox, sheet, p.nearby || []) };
  },
};

// Canyons added in the app

const canyonsView = {
  title: "Canyons ajoutés",
  searchHint: "Nom, numéro, département",
  empty: "Aucun canyon ajouté pour l'instant.",
  key: c => c.id,
  text: c => `${c.name} ${c.id} ${c.departement || ""} ${c.pays || ""}`,
  async load() {
    const all = await api("GET", "canyons");
    const filter = state.prefs.canyons;
    return all.filter(c => filter === "ALL" || c.status === filter).sort((a, b) => (b.updatedAt || "").localeCompare(a.updatedAt || ""));
  },
  headAction: () => h("a", { class: "btn small primary", href: "#/canyons/new" }, icon("plus"), "Ajouter"),
  filters: changed => h("div", { class: "filters-slot" }, segmented([["ALL", "Tous"], ["PUBLISHED", "Publiés"], ["HIDDEN", "Masqués"]], state.prefs.canyons, value => { state.prefs.canyons = value; rerenderFilters(); changed(); })),
  item: c => h("a", {},
    h("div", { class: "row1" }, h("span", { class: "title" }, c.name), h("span", { class: "when" }, ago(c.updatedAt))),
    h("div", { class: "row2" }, h("span", { class: "mono" }, `#${c.id}`), h("span", {}, `v${c.revision}`),
      c.status === "HIDDEN" ? tag("masqué", "amber") : null,
      h("span", {}, [c.departement, c.pays].filter(Boolean).join(", ")),
      c.pendingProposals ? tag(plural(c.pendingProposals, "proposition", "propositions"), "blue") : null)),
  placeholder: async () => placeholder(state.split.data.length ? "Choisissez un canyon, ou « Ajouter » pour en créer un." : "Aucun canyon ajouté. « Ajouter » pour en créer un."),
  async detail(id) {
    if (id === "new") return newCanyon();
    const c = await api("GET", "canyons/" + encodeURIComponent(id));
    const sheet = sheetForm(c.content, null);
    sheet.editable = true;
    const mapBox = h("div", { class: "map tall" });
    const compare = h("div", {});
    const content = [
      h("div", { class: "head" }, h("h2", {}, c.content.nom), h("span", { class: "mono meta" }, `#${c.id}`), c.status === "HIDDEN" ? tag("masqué de l'application", "amber") : tag("publié", "green")),
      h("div", { class: "meta-line" }, h("span", {}, `Version ${c.revision}`), h("span", {}, `créé le ${date(c.createdAt)}`), h("span", {}, `modifié ${ago(c.updatedAt)}`),
        h("a", { href: "#/tracks", onclick: () => { state.prefs.trackCanyon = c.id; state.prefs.trackDays = 0; savePrefs(); if (state.split) state.split.loaded = false; } }, plural(c.trackCount || 0, "trace partagée", "traces partagées")),
        h("a", { href: `${state.status?.publicUrl || ""}/c/${c.id}`, target: "_blank", rel: "noopener noreferrer" }, "page publique")),
      (c.pendingProposals || []).map(p => h("div", { class: "notice info" }, `Proposition de modification en attente (${ago(p.createdAt)}) : `, h("a", { href: "#/proposals/" + encodeURIComponent(p.id) }, "relire"))),
      nearbyNotices(c.nearby || []),
      h("h3", {}, "Versions"),
      h("table", {}, h("tr", {}, h("th", {}, "Version"), h("th", {}, "Date"), h("th", {}, "Origine"), h("th", {}, "Note"), h("th", {})),
        c.revisions.map(r => h("tr", {},
          h("td", {}, `v${r.revision}`, r.revision === c.revision ? " (actuelle)" : ""), h("td", {}, date(r.createdAt)), h("td", {}, ORIGINS[r.origin] || r.origin), h("td", {}, r.note || ""),
          h("td", {}, r.revision === c.revision ? null : h("div", { class: "filters" },
            button("Comparer", async () => { try { const rev = await api("GET", `canyons/${c.id}/revisions/${r.revision}`); compare.replaceChildren(h("h3", {}, `Version actuelle → v${r.revision}`), diffTable(rev.diffWithCurrent)); } catch (e) { fail(e); } }, "btn small"),
            button("Republier", () => { if (confirm(`Republier la version ${r.revision} ?`)) act(() => api("POST", `canyons/${c.id}/restore`, { revision: r.revision }), "Version republiée.", c.id); }, "btn small")))))),
      compare,
      h("div", { class: "grid-2" },
        h("div", {}, h("h3", {}, "Fiche actuelle"), sheet.form),
        h("div", {}, h("div", { class: "sticky-map" }, h("h3", {}, "Carte"), mapBox, legend(), h("h3", {}, "Canyons proches"), nearbyTable(c.nearby || [])))),
    ];
    const note = h("input", { class: "grow", placeholder: "Note de version (privée)", "aria-label": "Note de version" });
    const hidden = c.status === "HIDDEN";
    const actions = [
      note,
      button("Enregistrer une nouvelle version", () => act(() => api("PUT", `canyons/${c.id}`, { content: sheet.value(), note: note.value || null }), r => `Version ${r.revision} publiée.`, c.id), "btn primary", "check"),
      button(hidden ? "Réafficher dans l'application" : "Masquer de l'application", () => {
        if (!hidden && !confirm("Masquer ce canyon ? Il disparaît de l'application à la prochaine mise à jour du catalogue (l'historique est gardé).")) return;
        act(() => api("POST", `canyons/${c.id}/hidden`, { hidden: !hidden }), hidden ? "Réaffiché." : "Masqué.", c.id);
      }, hidden ? "btn" : "btn ghost-danger"),
    ];
    return { content, actions, after: () => buildSheetMap(mapBox, sheet, c.nearby || []) };
  },
};

function newCanyon() {
  const sheet = sheetForm({ points: [] }, null);
  sheet.editable = true;
  const mapBox = h("div", { class: "map tall" });
  const note = h("input", { class: "grow", placeholder: "Note de version (privée)", "aria-label": "Note de version" });
  const content = [
    h("div", { class: "head" }, h("h2", {}, "Ajouter un canyon")),
    h("p", { class: "meta" }, "Fiche ajoutée directement par l'admin, publiée sans relecture. Déplacez la carte puis « Point au centre de la carte » ; les points se déplacent à la souris. Obligatoires : le nom, un point (de n'importe quel type) et un texte. Pays, région, département, massif et bassin laissés vides sont repris du canyon le plus proche du point (l'entrée, sinon le premier point)."),
    h("div", { class: "grid-2" }, h("div", {}, sheet.form), h("div", {}, h("div", { class: "sticky-map" }, mapBox, legend()))),
  ];
  const actions = [note, button("Publier", () => act(() => api("POST", "canyons", { content: sheet.value(), note: note.value || null }), c => `Canyon #${c.id} publié.`).then(c => { if (c) go("canyons", c.id); }), "btn primary", "check")];
  return { content, actions, after: () => buildSheetMap(mapBox, sheet, []) };
}

// Community tracks

const tracksView = {
  title: "Traces",
  searchHint: "Canyon, numéro, auteur",
  empty: "Aucune trace pour ces filtres.",
  key: t => t.id,
  text: t => `${t.canyonName} ${t.canyonId} ${ROLES[t.role] || ""} ${t.author}`,
  async load() {
    const p = state.prefs;
    const params = new URLSearchParams();
    if (p.trackDays) params.set("days", p.trackDays);
    if (p.trackStanding) params.set("standing", p.trackStanding);
    if (p.trackRole) params.set("role", p.trackRole);
    if (p.trackCanyon) params.set("canyon", p.trackCanyon);
    return (await api("GET", "tracks?" + params)).tracks;
  },
  filters(changed) {
    const p = state.prefs;
    const update = fn => { fn(); rerenderFilters(); changed(); };
    const role = h("select", { "aria-label": "Rôle", onchange: e => update(() => { p.trackRole = e.target.value; }) },
      h("option", { value: "" }, "Tous les rôles"), Object.entries(ROLES).map(([k, l]) => h("option", { value: k }, l)));
    role.value = p.trackRole;
    return h("div", { class: "filters-slot", style: "display:flex;flex-direction:column;gap:8px" },
      h("div", { class: "filters" },
        segmented([[7, "7 j"], [30, "30 j"], [90, "90 j"], [0, "Tout"]], p.trackDays, value => update(() => { p.trackDays = Number(value); })),
        role),
      chips([["", "Toutes"], ["NEW", "Pas évaluées"], ["ENDORSED", "Approuvées"], ["DISPUTED", "Contestées"], ["DISCREDITED", "Écartées"]], p.trackStanding, value => update(() => { p.trackStanding = value; })),
      p.trackCanyon ? h("div", { class: "filters" }, h("button", { type: "button", class: "chip-filter on", onclick: () => update(() => { p.trackCanyon = null; }) }, `Canyon #${p.trackCanyon} ✕`)) : null);
  },
  item: t => h("a", {},
    h("div", { class: "row1" }, h("span", { class: "title" }, t.canyonName), h("span", { class: "when" }, ago(t.createdAt))),
    h("div", { class: "row2" },
      h("span", {}, h("span", { class: "line-key", style: `background:${ROLE_COLORS[t.role] || "#555"}` }), ROLES[t.role] || t.role),
      h("span", {}, km(t.lengthM)), t.ascentM !== null ? h("span", {}, `D+ ${t.ascentM} m`) : null,
      t.standing !== "NEW" ? labelled(STANDINGS, t.standing) : null,
      t.votes ? h("span", { class: "votes" }, h("span", { class: "up" }, `▲ ${t.up}`), h("span", { class: "down" }, `▼ ${t.down}`)) : null,
      t.canyonForbidden ? tag("canyon interdit", "red") : null)),
  async placeholder() {
    const tracks = state.split.visible;
    if (!tracks.length) return placeholder(state.split.loaded ? "Aucune trace pour ces filtres." : "Chargement…");
    const mapBox = h("div", { class: "map tall" });
    const content = [
      h("div", { class: "head" }, h("h2", {}, "Carte des traces"), h("span", { class: "meta" }, plural(tracks.length, "trace", "traces") + " (tracé simplifié) : cliquez une trace pour l'ouvrir.")),
      h("div", { style: "margin-top:12px" }, mapBox, roleLegend()),
      keysHint(),
    ];
    return {
      content,
      after() {
        const map = newMap(mapBox);
        if (!map) return;
        const bounds = [];
        for (const t of tracks) {
          const lines = latLngs(t.preview || []);
          if (!lines.length) continue;
          bounds.push(...lines.flat());
          L.polyline(lines, { color: ROLE_COLORS[t.role] || "#555", weight: 4, opacity: t.standing === "DISCREDITED" ? 0.45 : 0.9, dashArray: t.standing === "DISCREDITED" ? "6 6" : null })
            .bindTooltip(tip(`${t.canyonName} — ${ROLES[t.role] || t.role}, ${km(t.lengthM)}, ${ago(t.createdAt)}`), { sticky: true })
            .on("click", () => go("tracks", t.id))
            .addTo(map);
        }
        if (bounds.length) map.fitBounds(L.latLngBounds(bounds).pad(0.1), { maxZoom: 14 });
        else map.setView([44.5, 5.5], 7);
      },
    };
  },
  async detail(id) {
    const t = await api("GET", "tracks/" + encodeURIComponent(id));
    const mapBox = h("div", { class: "map tall" });
    const stat = (k, v) => h("div", { class: "stat" }, h("div", { class: "k" }, k), h("div", { class: "v" }, v));
    const content = [
      h("div", { class: "head" }, h("h2", {}, t.canyon.name),
        h("span", { class: "tag" }, h("span", { class: "line-key", style: `background:${ROLE_COLORS[t.role] || "#555"}` }), ROLES[t.role] || t.role),
        labelled(STANDINGS, t.standing), t.isReference ? tag("Trace de référence", "green") : null),
      h("div", { class: "meta-line" },
        h("span", {}, `Envoyée ${ago(t.createdAt)} (${date(t.createdAt)})`),
        h("span", {}, `enregistrée en ${month(t.recordedMonth)}`),
        h("span", { class: "mono" }, t.id)),
      t.canyon.forbidden ? h("div", { class: "notice danger" }, "Ce canyon est interdit dans le catalogue.") : null,
      !t.canyon.known ? h("div", { class: "notice warn" }, "Ce canyon n'est plus dans le catalogue.") : null,
      h("div", { class: "stats" },
        stat("Longueur", km(t.lengthM)), stat("Dénivelé +", t.ascentM !== null ? `${t.ascentM} m` : "—"), stat("Dénivelé −", t.descentM !== null ? `${t.descentM} m` : "—"),
        stat("Points gardés", t.pointCount), stat("Votes", h("span", { class: "votes" }, h("span", { class: "up" }, `▲ ${t.up}`), h("span", { class: "down" }, `▼ ${t.down}`)))),
      h("div", { class: "grid-2", style: "margin-top:16px" },
        h("div", {}, mapBox, h("div", { class: "legend" },
          h("span", {}, h("span", { class: "line-key", style: `background:${ROLE_COLORS[t.role] || "#555"}` }), "la trace"),
          h("span", {}, h("span", { class: "dot", style: "background:#2e7d32" }), "début"), h("span", {}, h("span", { class: "dot", style: "background:#c62828" }), "fin"),
          h("span", {}, h("span", { class: "dot", style: "background:#1f6feb" }), "points du canyon"))),
        h("div", { class: "cards", style: "grid-template-columns:1fr;align-content:start" },
          h("div", { class: "card" }, h("h3", {}, "Votes"),
            h("dl", { class: "kv" },
              h("dt", {}, "Comptés"), h("dd", {}, `${t.up} pour, ${t.down} contre (2 votes de chaque sens au plus par réseau)`),
              h("dt", {}, "Reçus"), h("dd", {}, `${t.rawVotes.up} pour, ${t.rawVotes.down} contre, depuis ${plural(t.rawVotes.networks, "réseau", "réseaux")}`),
              h("dt", {}, "Dernier vote"), h("dd", {}, t.rawVotes.lastAt ? ago(t.rawVotes.lastAt) : "—"),
              h("dt", {}, "Score"), h("dd", {}, String(t.score)))),
          h("div", { class: "card" }, h("h3", {}, "Auteur"),
            h("p", { class: "meta", style: "margin:0 0 8px" }, h("span", { class: "mono" }, t.author + "…"), ` · ${plural(t.authorTracks.length, "trace envoyée", "traces envoyées")}`,
              t.authorsOnSameNetwork > 1 ? ` · ${t.authorsOnSameNetwork} auteurs de traces sur son réseau` : ""),
            h("div", { class: "feed" }, t.authorTracks.slice(0, 8).map(o => h("a", { href: "#/tracks/" + encodeURIComponent(o.id) },
              h("div", { class: "txt" }, o.id === t.id ? h("strong", {}, o.canyonName) : o.canyonName, h("small", {}, `${ROLES[o.role] || o.role} · ${km(o.lengthM)}`)),
              h("span", { class: "when" }, ago(o.createdAt)))))),
          h("div", { class: "card" }, h("h3", {}, "Canyon"),
            h("dl", { class: "kv" },
              h("dt", {}, "Numéro"), h("dd", {}, t.canyon.app ? h("a", { href: "#/canyons/" + t.canyonId }, `#${t.canyonId} (ajouté dans l'app)`) : `#${t.canyonId}`),
              t.canyon.cotation ? [h("dt", {}, "Cotation"), h("dd", {}, t.canyon.cotation)] : null,
              h("dt", {}, "Traces"), h("dd", {}, h("a", { href: "#/tracks", onclick: () => { state.prefs.trackCanyon = t.canyonId; state.prefs.trackDays = 0; state.prefs.trackStanding = ""; state.prefs.trackRole = ""; savePrefs(); state.split.loaded = false; rerenderFilters(); } }, plural(t.canyonTrackCount, "trace", "traces") + " sur ce canyon")),
              t.canyon.url ? [h("dt", {}, "Fiche"), h("dd", {}, h("a", { href: t.canyon.url, target: "_blank", rel: "noopener noreferrer" }, "descente-canyon.com"))] : null)))),
      keysHint(),
    ];
    const actions = [
      button("Télécharger le GPX", () => download(`tracks/${encodeURIComponent(id)}/gpx`, `trace-${id}.gpx`).catch(fail), "btn", "download"),
      h("a", { class: "btn", href: t.publicLink, target: "_blank", rel: "noopener noreferrer" }, icon("external"), "Lien public"),
      h("span", { class: "grow" }),
      button("Retirer la trace", () => {
        if (!confirm("Retirer définitivement cette trace du serveur ?\n\nLes votes trient les traces sans intervention : ce retrait est réservé aux demandes légales ou aux abus manifestes. L'auteur n'en est pas prévenu.")) return;
        const n = neighbourOf(id);
        act(() => api("DELETE", "tracks/" + encodeURIComponent(id)), "Trace retirée.", n);
      }, "btn ghost-danger", "trash"),
    ];
    return {
      content,
      actions,
      after() {
        const map = newMap(mapBox);
        if (!map) return;
        const lines = latLngs(t.geometry);
        for (const [lat, lon] of t.canyon.points || []) L.circleMarker([lat, lon], { radius: 6, color: "#1f6feb", weight: 2, fillOpacity: .35 }).bindTooltip(tip("Point du canyon")).addTo(map);
        L.polyline(lines, { color: "#fff", weight: 7, opacity: .8 }).addTo(map);
        L.polyline(lines, { color: ROLE_COLORS[t.role] || "#555", weight: 4 }).addTo(map);
        const first = lines[0]?.[0];
        const lastSegment = lines[lines.length - 1];
        const last = lastSegment?.[lastSegment.length - 1];
        if (first) L.circleMarker(first, { radius: 7, color: "#fff", weight: 2, fillColor: "#2e7d32", fillOpacity: 1 }).bindTooltip(tip("Début")).addTo(map);
        if (last) L.circleMarker(last, { radius: 7, color: "#fff", weight: 2, fillColor: "#c62828", fillOpacity: 1 }).bindTooltip(tip("Fin")).addTo(map);
        const all = lines.flat();
        if (all.length) map.fitBounds(L.latLngBounds(all).pad(0.15), { maxZoom: 16 });
        else map.setView([44.5, 5.5], 7);
      },
    };
  },
};

// Idea box

const feedbackView = {
  title: "Retours",
  searchHint: "Texte du message",
  empty: "Aucun retour.",
  key: m => m.id,
  text: m => `${m.excerpt} ${FEEDBACK_KINDS[m.kind]?.[0] || ""}`,
  async load() {
    const all = await api("GET", "feedback?status=" + state.prefs.feedback);
    return all.filter(m => !state.prefs.feedbackKind || m.kind === state.prefs.feedbackKind);
  },
  filters: changed => h("div", { class: "filters-slot", style: "display:flex;flex-direction:column;gap:8px" },
    segmented([["OPEN", "Ouverts"], ["CLOSED", "Clos"], ["ALL", "Tous"]], state.prefs.feedback, value => { state.prefs.feedback = value; rerenderFilters(); changed(); }),
    chips([["", "Tous"], ["BUG", "Bugs"], ["IDEA", "Idées"], ["CHANGE", "Améliorations"]], state.prefs.feedbackKind, value => { state.prefs.feedbackKind = value; rerenderFilters(); changed(); })),
  item: m => h("a", { class: m.status === "NEW" ? "unread" : "" },
    h("div", { class: "row1" }, h("span", { class: "title" }, m.excerpt), h("span", { class: "when" }, ago(m.createdAt))),
    h("div", { class: "row2" }, labelled(FEEDBACK_KINDS, m.kind), labelled(FEEDBACK_STATUS, m.status),
      m.replied ? h("span", {}, "répondu") : null, m.hasContact ? h("span", {}, "contact") : null)),
  placeholder: async () => placeholder(state.split.data.length ? "Choisissez un retour." : "Aucun retour pour ces filtres."),
  async detail(id) {
    let m = await api("GET", "feedback/" + encodeURIComponent(id));
    // Opening a new message marks it read: the author sees "Lu" in the app.
    if (m.status === "NEW") {
      try {
        m = await api("POST", "feedback/" + encodeURIComponent(id), { status: "READ" });
        const item = state.split.data.find(x => x.id === id);
        if (item) { item.status = "READ"; renderList(); }
        refreshStatus();
      } catch (e) { fail(e); }
    }
    const counts = m.authorStats.counts || {};
    let status = m.status;
    const statusBox = h("div", {});
    const renderStatus = () => statusBox.replaceChildren(segmented(Object.entries(FEEDBACK_STATUS).filter(([k]) => k !== "NEW").map(([k, [l]]) => [k, l]), status, value => { status = value; markDirty(); renderStatus(); }));
    renderStatus();
    const reply = h("textarea", { placeholder: "Réponse visible dans l'app de l'auteur", oninput: markDirty, "aria-label": "Réponse" }, m.reply || "");
    const technical = m.technical ? Object.keys(TECHNICAL).filter(k => m.technical[k]).map(k => [h("dt", {}, TECHNICAL[k]), h("dd", {}, String(m.technical[k]))]) : [];
    const contact = m.contact;
    const content = [
      h("div", { class: "head" }, h("h2", {}, (FEEDBACK_KINDS[m.kind] || [m.kind])[0]), labelled(FEEDBACK_STATUS, m.status), m.authorStats.blocked ? tag("auteur bloqué", "red") : null),
      h("div", { class: "meta-line" }, h("span", {}, `Envoyé ${ago(m.createdAt)} (${date(m.createdAt)})`),
        h("span", {}, `Auteur ${m.author}… : ${Object.entries(counts).map(([k, v]) => `${v} ${(FEEDBACK_STATUS[k] || [k])[0].toLowerCase()}`).join(", ")}`), h("span", { class: "mono" }, m.id)),
      h("div", { class: "message" }, m.text),
      h("div", { class: "cards" },
        h("div", { class: "card" }, h("h3", {}, "Contact"),
          contact
            ? h("dl", { class: "kv" },
                contact.username ? [h("dt", {}, "Compte du site"), h("dd", {}, contact.username)] : null,
                contact.email ? [h("dt", {}, "E-mail"), h("dd", {}, h("a", { href: "mailto:" + encodeURIComponent(contact.email).replace("%40", "@") }, contact.email))] : null)
            : h("p", { class: "meta", style: "margin:0" }, "Anonyme : la réponse ci-dessous est le seul moyen de répondre.")),
        h("div", { class: "card" }, h("h3", {}, "Infos techniques"), technical.length ? h("dl", { class: "kv" }, technical) : h("p", { class: "meta", style: "margin:0" }, "Non jointes."))),
      h("h3", {}, "Statut et réponse"),
      m.repliedAt ? h("p", { class: "meta" }, `Réponse envoyée ${ago(m.repliedAt)} (${date(m.repliedAt)})`) : null,
      h("div", { class: "reply" }, statusBox, reply),
      keysHint(),
    ];
    const actions = [
      button("Enregistrer", () => act(() => api("POST", "feedback/" + encodeURIComponent(id), { status, reply: reply.value }), "Enregistré : l'auteur le verra dans l'app.", id), "btn primary", "check"),
      h("span", { class: "grow" }),
      m.authorStats.blocked
        ? button("Débloquer l'auteur", () => act(() => api("POST", `feedback/${encodeURIComponent(id)}/unblock`), "Auteur débloqué.", id), "btn")
        : button("Bloquer l'auteur", () => {
            if (!confirm("Bloquer cet auteur ? Ses retours ouverts passent en « Non retenu », et ses prochains retours et propositions de canyons seront refusés.")) return;
            act(() => api("POST", `feedback/${encodeURIComponent(id)}/block`), r => `Auteur bloqué (${r.declined} retour(s) clos).`, id);
          }, "btn ghost-danger", "ban"),
      button("Supprimer", () => {
        if (!confirm("Supprimer ce retour du serveur ? L'auteur ne le verra plus dans l'app.")) return;
        const n = neighbourOf(id);
        act(() => api("DELETE", "feedback/" + encodeURIComponent(id)), "Supprimé.", n);
      }, "btn ghost-danger", "trash"),
    ];
    return { content, actions };
  },
};

const VIEWS = { proposals: proposalsView, canyons: canyonsView, tracks: tracksView, feedback: feedbackView };

// Dashboard

function jobHealth(o) {
  const rows = [];
  const catalog = o.jobs.catalog;
  if (!catalog) rows.push(["idle", "Catalogue", "Pas encore lancé"]);
  else {
    const age = hoursSince(catalog.finishedAt);
    const result = catalog.aborted ? `arrêté : ${catalog.aborted}` : catalog.published ? "publié" : catalog.unchanged ? "sans changement" : catalog.dryRun ? "essai" : "terminé";
    rows.push([catalog.aborted ? "bad" : age > 30 ? "warn" : "ok", "Catalogue (chaque nuit)", `${ago(catalog.finishedAt)} · ${result}`]);
  }
  const predictions = o.jobs.predictions;
  if (!predictions) rows.push(["idle", "Estimations de débit", "Pas encore lancées"]);
  else {
    const age = hoursSince(predictions.finishedAt);
    const result = predictions.aborted ? `arrêtées : ${predictions.aborted}` : predictions.published ? `${predictions.estimated ?? "?"} canyons estimés` : predictions.unpublished ? `non publiées : ${predictions.unpublished}` : "terminées";
    rows.push([predictions.aborted ? "bad" : age > 8 || predictions.unpublished ? "warn" : "ok", "Estimations de débit (4 fois par jour)", `${ago(predictions.finishedAt)} · ${result}`]);
  }
  rows.push([o.publication.publicationUpToDate ? "ok" : "warn", "Canyons ajoutés dans le catalogue", o.publication.publicationUpToDate ? "à jour" : "publication dans ≤ 10 min"]);
  const m = o.manifest;
  rows.push([m.sequence ? "ok" : "idle", "Manifeste signé", m.generatedAt ? `${ago(m.generatedAt)} · séquence ${m.sequence}` : "jamais publié"]);
  const disk = o.storage.disk;
  if (disk) {
    const share = disk.free / disk.total;
    rows.push([share < 0.05 ? "bad" : share < 0.15 ? "warn" : "ok", "Disque", `${bytes(disk.free)} libres sur ${bytes(disk.total)} · base ${bytes(o.storage.databaseBytes)}`]);
  }
  return h("div", { class: "health" }, rows.map(([level, title, text]) => h("div", { class: "health-row" }, h("span", { class: "state " + level }), h("div", { class: "txt" }, title, h("small", {}, text)))));
}

const ACTIVITY = {
  track: { icon: "route", color: "blue", link: a => "#/tracks/" + encodeURIComponent(a.id), title: a => `Trace ${(ROLES[a.role] || a.role).toLowerCase()} · ${a.canyonName}`, sub: a => km(a.lengthM) },
  proposal: { icon: "inbox", color: "violet", link: a => "#/proposals/" + encodeURIComponent(a.id), title: a => `${a.kind === "NEW" ? "Canyon proposé" : "Modification proposée"} · ${a.name || "(sans nom)"}`, sub: a => a.kind === "EDIT" ? `canyon #${a.canyonId}` : "" },
  decision: { icon: "check", color: "green", link: a => "#/proposals/" + encodeURIComponent(a.id), title: a => `${a.status === "APPROVED" ? "Publiée" : "Refusée"} · ${a.name || "(sans nom)"}`, sub: () => "décision" },
  feedback: { icon: "message", color: "amber", link: a => "#/feedback/" + encodeURIComponent(a.id), title: a => `${(FEEDBACK_KINDS[a.kind] || [a.kind])[0]} · ${a.excerpt}`, sub: a => (FEEDBACK_STATUS[a.status] || [a.status])[0] },
};
const SOFT = { blue: "var(--accent-soft);color:var(--accent-text)", violet: "var(--violet-soft);color:var(--violet)", green: "var(--ok-soft);color:var(--ok)", amber: "var(--warn-soft);color:var(--warn)" };

async function dashboardPage() {
  const [o, pending, open] = await Promise.all([api("GET", "overview"), api("GET", "proposals?status=PENDING"), api("GET", "feedback?status=OPEN")]);
  state.status = { ...(state.status || {}), pendingProposals: o.counts.proposals.pending, newFeedback: o.counts.feedback.new, recentTracks: o.tracks.sent.week, publicationUpToDate: o.publication.publicationUpToDate };
  updateBadges();
  const c = o.counts;
  const t = o.tracks;
  const kpi = (label, value, sub, href, alert) => h(href ? "a" : "div", { class: "kpi" + (alert ? " alert" : ""), href }, h("div", { class: "k" }, label), h("div", { class: "v" }, value), h("div", { class: "s" }, sub));
  const todo = [
    ...pending.slice(0, 6).map(p => h("a", { href: "#/proposals/" + encodeURIComponent(p.id) },
      h("span", { class: "ico", style: "background:" + SOFT.violet }, icon("inbox")),
      h("div", { class: "txt" }, p.name || "(sans nom)", h("small", {}, p.kind === "NEW" ? "Nouveau canyon à relire" : `Modification du canyon #${p.canyonId}`)),
      h("span", { class: "when" }, ago(p.createdAt)))),
    ...open.filter(m => m.status === "NEW").slice(0, 6).map(m => h("a", { href: "#/feedback/" + encodeURIComponent(m.id) },
      h("span", { class: "ico", style: "background:" + SOFT.amber }, icon("message")),
      h("div", { class: "txt" }, m.excerpt, h("small", {}, `${(FEEDBACK_KINDS[m.kind] || [m.kind])[0]} non lu`)),
      h("span", { class: "when" }, ago(m.createdAt)))),
  ];
  const feed = o.activity.map(a => {
    const kind = ACTIVITY[a.type];
    return h("a", { href: kind.link(a) },
      h("span", { class: "ico", style: "background:" + SOFT[kind.color] }, icon(kind.icon)),
      h("div", { class: "txt" }, kind.title(a), h("small", {}, kind.sub(a))),
      h("span", { class: "when" }, ago(a.at)));
  });
  return [
    h("div", { class: "page-head" }, h("h1", {}, "Tableau de bord"), h("span", { class: "meta" }, `Mis à jour ${ago(o.generatedAt)}`), button("Actualiser", () => route(), "btn small", "refresh")),
    h("div", { class: "kpis" },
      kpi("À relire", c.proposals.pending, `${plural(c.proposals.week, "proposition reçue", "propositions reçues")} en 7 j`, "#/proposals", c.proposals.pending > 0),
      kpi("Retours nouveaux", c.feedback.new, `${c.feedback.open} ouverts · ${c.feedback.week} en 7 j`, "#/feedback", c.feedback.new > 0),
      kpi("Traces (7 j)", t.sent.week, `${t.total} au total · ${t.byStanding.DISCREDITED || 0} écartées`, "#/tracks"),
      kpi("Votes (7 j)", t.votes.week, `${t.votes.day} ces dernières 24 h`, null),
      kpi("Canyons ajoutés", c.appCanyons.published, `${c.appCanyons.hidden} masqué(s)`, "#/canyons"),
      kpi("Liens partagés actifs", c.shares.active, `${c.shares.week} créés en 7 j`, null)),
    h("div", { class: "cards" },
      h("div", { class: "card" }, h("h3", {}, "À traiter"), todo.length ? h("div", { class: "feed" }, todo) : h("p", { class: "meta" }, "Rien en attente.")),
      h("div", { class: "card" }, h("h3", {}, "Activité des 30 derniers jours"), feed.length ? h("div", { class: "feed" }, feed) : h("p", { class: "meta" }, "Aucune contribution.")),
      h("div", { class: "card" }, h("h3", {}, "État du serveur"), jobHealth(o), h("p", { style: "margin:12px 0 0" }, h("a", { href: "#/server" }, "Détails du serveur")))),
  ];
}

// Sources

const KINDS = { rain: "pluie", river: "rivière", weather: "météo", site: "débits signalés", job: "serveur" };
const SOURCE_STATES = {
  OK: ["Normal", "green"], ERRORS: ["Erreurs", "amber"], ZONE: ["Zone muette", "amber"], PARTIAL: ["En retard", "amber"],
  DOWN: ["En panne", "red"], NO_DATA: ["Aucune valeur", "red"], STARTING: ["Démarrage", "green"],
};
const GAUGE_STATES = { late: ["Muette", "amber"], none: ["Sans valeur depuis 90 j", ""], ok: ["À jour", "green"] };

function isoDay(value, offset) {
  const moment = new Date(value + "T00:00:00Z");
  moment.setUTCDate(moment.getUTCDate() + offset);
  return moment.toISOString().slice(0, 10);
}
function shortDay(value) { return value ? new Date(value.slice(0, 10) + "T12:00:00Z").toLocaleDateString("fr-FR", { day: "numeric", month: "short" }) : "jamais"; }

/** One square per day, oldest first; [last] is the day of the rightmost one. */
function strip(letters, last) {
  const names = { f: "complet", p: "partiel", n: "rien", w: "pas encore attendu" };
  const full = [...letters].filter(l => l === "f").length;
  return h("div", { class: "strip", role: "img", "aria-label": `${full} jours complets sur ${letters.length}` },
    [...letters].map((letter, i) => h("span", { class: letter, title: `${shortDay(isoDay(last, i - letters.length + 1))} : ${names[letter]}` })));
}

/** The strip of a gauge from its "1101…" days; a missing recent day is not late yet. */
function gaugeStrip(days, today, lag) {
  const letters = [...days].map((d, i) => d === "1" ? "f" : days.length - i < lag ? "w" : "n").join("");
  return strip(letters, isoDay(today, -1));
}

function alertText(a) {
  const since = a.since ? ` depuis le ${shortDay(a.since)}` : "";
  const gauges = plural(a.gauges, "station", "stations");
  if (a.type === "STALE") return ["Panne", `Tâche des estimations : dernier bilan ${ago(a.since)}`, "Les états ci-dessous datent de ce passage."];
  if (a.type === "GRID") return ["Erreur", `${a.label} : la grille des derniers débits n'a pas pu être lue`, a.error];
  if (a.kind === "weather") return [a.level === "bad" ? "Panne" : "Retard", `${a.label} : des prévisions météo sont périmées`, a.error || "Voir la tâche des estimations."];
  if (a.kind === "site") return ["Panne", `${a.label} : les débits signalés ne sont plus lus`, a.error || "Grille des derniers débits vide."];
  const name = `${a.label} (${KINDS[a.kind]})`;
  const last = a.since ? ` (dernière valeur le ${shortDay(a.since)})` : "";
  if (a.type === "DOWN") return ["Panne", `${name} : aucune station à jour${last}`, a.error || "La source ne renvoie plus rien, sans erreur signalée."];
  if (a.type === "NO_DATA") return ["Panne", `${name} : aucune valeur reçue`, a.error || "La source n'a jamais répondu pour ses stations."];
  if (a.type === "ZONE") return ["Zone muette", `${name} · ${a.zone} : ${gauges} sans valeur après le ${shortDay(a.since)}`, a.relayed ? `${a.relayed} relayées par ${a.relay} dans l'app ; les autres stations de la source répondent.` : "D'autres stations de la source répondent."];
  return ["Retard", `${name} : ${gauges} en retard`, a.error || `La plus ancienne n'a rien${since}.`];
}

function sourceCount(s) {
  if (s.kind === "weather") return `${s.fresh} / ${s.total} mailles` + (s.calls !== null && s.calls !== undefined ? ` · quota ${share(s.calls, s.callsLimit)}` : "");
  if (s.kind === "site") return s.gridCells ? `${s.gridCells} relevés sur la grille` : "grille vide";
  return `${s.fresh} / ${s.total}`;
}

function gaugeRows(data, showAll) {
  const { today, source, gauges } = data;
  const rows = [];
  const heading = text => h("tr", { class: "zone" }, h("th", { colspan: 5 }, text));
  let zone = null;
  for (const g of gauges) {
    if (g.state === "ok" && !showAll) continue;
    if (g.zone && g.zone !== zone) rows.push(heading(`${g.zone} : ${plural(gauges.filter(o => o.zone === g.zone).length, "station arrêtée", "stations arrêtées ensemble")}`));
    if (!g.zone && zone) rows.push(heading("Autres stations"));
    zone = g.zone;
    rows.push(h("tr", {},
      h("td", {}, g.name, h("small", { class: "meta" }, " " + g.code)),
      h("td", {}, labelled(GAUGE_STATES, g.state), g.state !== "ok" && g.relay ? h("small", { class: "meta" }, ` relayée par ${g.relay}`) : null),
      h("td", {}, shortDay(g.last)),
      h("td", { class: "num" }, String(g.canyons)),
      h("td", {}, gaugeStrip(g.days, today, source.lag))));
  }
  return rows;
}

function gaugeDetail(data) {
  const { source, gauges } = data;
  const card = h("div", { class: "card", tabindex: "-1" });
  const render = showAll => {
    const upToDate = gauges.filter(g => g.state === "ok").length;
    const rows = gaugeRows(data, showAll);
    card.replaceChildren();
    add(card,
      h("h3", {}, `${source.label} (${KINDS[source.kind]}) : détail`),
      source.errors.length ? h("div", { class: "notice warn" }, h("strong", {}, "Erreurs de la dernière lecture"), source.errors.map(e => h("div", { class: "mono" }, e))) : null,
      !gauges.length ? h("p", { class: "meta" }, "Pas de station pour cette source : voir la tâche des estimations dans Serveur.") : null,
      rows.length ? h("div", { class: "table-scroll" }, h("table", {},
        h("tr", {}, h("th", {}, "Station"), h("th", {}, "État"), h("th", {}, "Dernière valeur"), h("th", { class: "num" }, "Canyons"), h("th", {}, "30 derniers jours")), rows))
        : gauges.length ? h("p", { class: "meta" }, "Toutes les stations sont à jour.") : null,
      upToDate && !showAll ? h("p", {}, button(`Afficher aussi ${plural(upToDate, "station à jour", "stations à jour")}`, () => render(true), "btn small")) : null);
  };
  render(false);
  return card;
}

async function sourcesPage(selected) {
  const o = await api("GET", "sources");
  state.status = { ...(state.status || {}), sourceAlerts: o.alerts.length };
  updateBadges();
  const head = h("div", { class: "page-head" }, h("h1", {}, "Sources de données"),
    o.computedAt ? h("span", { class: "meta", title: date(o.computedAt) }, `Bilan ${ago(o.computedAt)}`) : null,
    button("Actualiser", () => route(), "btn small", "refresh"));
  if (!o.computedAt) return [head, h("div", { class: "card" }, h("p", { class: "meta" }, "Pas encore de bilan : il est écrit à la fin de la prochaine tâche des estimations."))];

  const holder = h("div", {});
  const rows = new Map();
  let wanted = null;
  const open = async (id, scroll) => {
    wanted = id;
    for (const [key, row] of rows) row.classList.toggle("selected", key === id);
    try {
      const data = await api("GET", "sources/" + encodeURIComponent(id));
      if (wanted !== id) return;
      const card = gaugeDetail(data);
      holder.replaceChildren(card);
      if (scroll) {
        history.replaceState(null, "", "#/sources/" + encodeURIComponent(id));
        state.hash = location.hash;
        card.scrollIntoView({ behavior: "smooth", block: "start" });
        card.focus({ preventScroll: true });
      }
    } catch (e) { fail(e); }
  };

  const alerts = o.alerts.map(a => {
    const [level, title, detail] = alertText(a);
    return h("button", { type: "button", class: "alert-row", onclick: () => a.source ? open(a.source, true) : go("server") },
      tag(level, a.level === "bad" ? "red" : "amber"),
      h("span", { class: "txt" }, title, h("small", {}, detail || "")),
      a.canyons ? h("span", { class: "when" }, plural(a.canyons, "canyon concerné", "canyons concernés")) : null);
  });
  const lines = o.sources.map(s => {
    const gauged = s.kind === "rain" || s.kind === "river";
    const row = h("tr", {},
      h("td", {}, h("button", { type: "button", class: "link", onclick: () => open(s.id, true) }, s.label), h("small", { class: "meta" }, " " + KINDS[s.kind])),
      h("td", {}, labelled(SOURCE_STATES, s.state)),
      h("td", { class: "num" }, sourceCount(s)),
      h("td", { class: "num" }, gauged ? plural(s.lag, "jour", "jours") : "–"),
      h("td", {}, strip(s.strip, gauged ? isoDay(o.today, -1) : o.today)));
    rows.set(s.id, row);
    return row;
  });
  const content = [
    head,
    h("div", { class: "card" }, h("h3", {}, "À regarder"),
      alerts.length ? h("div", { class: "alert-list" }, alerts) : h("p", { class: "meta" }, "Rien à signaler.")),
    h("div", { class: "card" }, h("h3", {}, "Toutes les sources"),
      h("p", { class: "meta", style: "margin:-2px 0 10px" }, "Une case par jour : la part des stations qui ont une valeur. Vert : presque toutes. Orange : une partie manque. Rouge rayé : aucune. Gris : pas encore attendu."),
      h("div", { class: "table-scroll" }, h("table", {},
        h("tr", {}, h("th", {}, "Source"), h("th", {}, "État"), h("th", { class: "num" }, "À jour"), h("th", { class: "num" }, "Alerte après"), h("th", {}, "30 derniers jours")),
        lines))),
    holder,
  ];
  const first = selected && rows.has(selected) ? selected : (o.alerts.find(a => a.source) || {}).source;
  if (first && rows.has(first)) await open(first, false);
  return content;
}

// Server

const REPORT_LABELS = {
  startedAt: "Début", finishedAt: "Fin", published: "Publié", unchanged: "Sans changement", aborted: "Arrêté", detail: "Détail",
  appCanyons: "Canyons ajoutés", dataVersion: "Version des données", dryRun: "Essai", counts: "Comptes", catalogChanges: "Fiches modifiées",
  unpublished: "Non publié", estimated: "Canyons estimés", ready: "Prêts", modelVersion: "Modèle", gridCells: "Mailles météo",
  gridError: "Erreur météo", gaugeError: "Erreur pluviomètres", size: "Taille", debitPages: "Pages de débits", liveCheck: "Vérification en direct", file: "Rapport",
};

function reportValue(key, value) {
  if (value === true) return "oui";
  if (value === false) return "non";
  if (key === "startedAt" || key === "finishedAt") return h("span", { title: date(value) }, ago(value));
  if (key === "size") return bytes(value);
  if (value && typeof value === "object") return Object.entries(value).map(([k, v]) => `${v} ${REPORT_PARTS[k] || k}`).join(" · ");
  return String(value);
}

function reportCard(title, report, schedule) {
  return h("div", { class: "card" }, h("h3", {}, title), h("p", { class: "meta", style: "margin:-2px 0 10px" }, schedule),
    report ? h("dl", { class: "kv" }, Object.entries(report).filter(([, v]) => v !== null && v !== undefined).map(([k, v]) => [h("dt", {}, REPORT_LABELS[k] || k), h("dd", { class: k === "file" ? "mono" : "" }, reportValue(k, v))]))
      : h("p", { class: "meta" }, "Aucun rapport pour l'instant."));
}

const SLOTS = ["00:20", "06:40", "12:40", "18:40"];

function share(part, whole) {
  return whole ? `${Math.round(100 * part / whole)} %` : "–";
}

function journalCard(j) {
  const card = h("div", { class: "card" }, h("h3", {}, "Journal des estimations"));
  if (!j) return add(card, h("p", { class: "meta" }, "Pas encore de journal : il démarre à la prochaine tâche des estimations."));
  const shadow = j.shadow;
  const shadowText = !shadow ? "aucun (dossier modele_statistique/shadow/ absent)"
    : shadow.error ? `erreur : ${shadow.error}`
    : shadow.skipped ? `${shadow.model} · identique au modèle publié, ignoré`
    : `${shadow.model}${shadow.missingFeatures && shadow.missingFeatures.length ? ` · variables non calculées : ${shadow.missingFeatures.join(", ")}` : ""}`;
  const horizon = n => (n ? `J+${n}` : "J0");
  const slot = n => SLOTS[n] || String(n);
  const num = text => h("td", { class: "num" }, text);
  const head = (...labels) => h("tr", {}, labels.map((label, i) => h("th", { class: i > 1 ? "num" : "" }, label)));
  const scroll = table => h("div", { class: "table-scroll" }, table);
  // One table per model: the published one first, then the shadow, then the older ones.
  const groups = new Map();
  for (const r of j.rows || []) {
    const key = `${r.shadow ? 1 : 0}:${r.model}`;
    if (!groups.has(key)) groups.set(key, { model: r.model, shadow: r.shadow, rows: [] });
    groups.get(key).rows.push(r);
  }
  const order = g => (g.shadow ? 1 : g.model === j.model ? 0 : 2);
  const tables = [...groups.values()].sort((a, b) => order(a) - order(b)).map(g => [
    h("h3", {}, g.shadow ? "Modèle fantôme " : g.model === j.model ? "Modèle publié " : "Ancien modèle ", h("span", { class: "mono", style: "text-transform:none" }, g.model)),
    scroll(h("table", {}, head("Jour", "Calcul", "Relevés", "Exact", "±1 niveau", "Gros repérés", "RPS"),
      g.rows.map(r => h("tr", {}, h("td", {}, horizon(r.horizon)), h("td", {}, slot(r.slot)), num(String(r.reports)),
        num(share(r.exact, r.reports)), num(share(r.withinOne, r.reports)), num(r.highReports ? `${r.highCaught} sur ${r.highReports}` : "–"),
        num(r.rps === null || r.rps === undefined ? "–" : r.rps.toFixed(4)))))),
  ]);
  const pairs = (j.shadowVsMain || []).map(r => h("tr", {}, h("td", {}, horizon(r.horizon)), h("td", {}, slot(r.slot)), num(String(r.pairs)),
    num(r.rpsMain.toFixed(4)), num(r.rpsShadow.toFixed(4)), num(share(r.exactMain, r.pairs)), num(share(r.exactShadow, r.pairs))));
  return add(card,
    h("p", { class: "meta", style: "margin:-2px 0 10px" }, `Chaque estimation des tâches de ${SLOTS.join(", ")} UTC, comparée aux débits signalés ensuite (${j.days} derniers jours). RPS : erreur de probabilité, la mesure du walk-forward (plus bas = mieux).`),
    h("dl", { class: "kv" },
      h("dt", {}, "En attente d'un relevé"), h("dd", {}, String(j.pending)),
      h("dt", {}, "Gardées (avec relevé)"), h("dd", {}, `${j.kept} dont ${j.keptWithFeatures} avec leurs variables`),
      h("dt", {}, "Relevés"), h("dd", {}, String(j.reports)),
      h("dt", {}, "Taille"), h("dd", {}, bytes(j.bytes)),
      h("dt", {}, "Modèle fantôme"), h("dd", {}, shadowText),
      h("dt", {}, "Mis à jour"), h("dd", {}, j.at ? h("span", { title: date(j.at) }, ago(j.at)) : "–")),
    tables.length ? tables : h("p", { class: "meta" }, "Aucun débit signalé pour les estimations gardées pour l'instant."),
    pairs.length ? [h("h3", {}, "Fantôme contre publié, sur les mêmes estimations"),
      scroll(h("table", {}, head("Jour", "Calcul", "Paires", "RPS publié", "RPS fantôme", "Exact publié", "Exact fantôme"), pairs))] : null);
}

async function serverPage() {
  const [o, sessions] = await Promise.all([api("GET", "overview"), api("GET", "sessions")]);
  const m = o.manifest;
  const p = o.publication;
  const manifestCard = h("div", { class: "card" }, h("h3", {}, "Manifeste lu par les téléphones"),
    m.error ? h("div", { class: "notice danger" }, m.error) : [
      h("dl", { class: "kv" },
        h("dt", {}, "Séquence"), h("dd", {}, String(m.sequence)),
        h("dt", {}, "Signé"), h("dd", {}, m.generatedAt ? `${date(m.generatedAt)} (${ago(m.generatedAt)})` : "jamais"),
        h("dt", {}, "Version minimale"), h("dd", {}, m.minVersionCode ? `code ${m.minVersionCode}` : "aucune"),
        h("dt", {}, "Catalogue"), h("dd", {}, m.catalog ? `${m.catalog.dataVersion} · ${m.catalog.canyonCount} canyons · ${bytes(m.catalog.size)}` : "aucun"),
        h("dt", {}, "Estimations"), h("dd", {}, m.predictions ? `${m.predictions.dataVersion} · ${bytes(m.predictions.size)}` : "aucune")),
      h("h3", {}, "Fonctions"),
      h("div", { class: "filters" }, Object.entries(m.features || {}).map(([k, v]) => tag(`${FEATURES[k] || k} : ${v ? "oui" : "non"}`, v ? "green" : ""))),
      h("h3", {}, "Messages"),
      m.messages.length ? h("div", { class: "feed" }, m.messages.map(msg => h("div", { class: "feed-row" },
        h("div", { class: "txt" }, h("span", { class: "mono" }, msg.id), " ", tag(msg.level === "warning" ? "avertissement" : "info", msg.level === "warning" ? "amber" : "blue"), h("small", {}, msg.text), msg.link ? h("small", {}, msg.link) : null))))
        : h("p", { class: "meta" }, "Aucun message."),
      h("p", { class: "meta", style: "margin:12px 0 0" }, "Fonctions et messages se changent sur le VPS (il faut la clé de signature, que cet outil n'a pas) :"),
      h("pre", { class: "cmd" }, "cd /srv/dc/repo/server/deploy\ndocker compose run --rm --no-deps jobs manifest show\n… manifest feature canyonProposals off\n… manifest message-add --id … --level info --fr \"…\""),
    ]);
  const sessionRows = sessions.map(s => h("tr", {}, h("td", {}, s.client, s.current ? " " : null, s.current ? tag("cette session", "blue") : null), h("td", {}, ago(s.createdAt)), h("td", {}, ago(s.lastSeenAt)), h("td", {}, day(s.expiresAt))));
  return [
    h("div", { class: "page-head" }, h("h1", {}, "Serveur"), button("Actualiser", () => route(), "btn small", "refresh")),
    h("div", { class: "cards wide" },
      h("div", { class: "card" }, h("h3", {}, "En bref"), jobHealth(o)),
      reportCard("Tâche catalogue", o.jobs.catalog, "Chaque nuit à 02:15 UTC, et dans les 10 min après une publication de canyon ajouté."),
      reportCard("Tâche des estimations", o.jobs.predictions, "À 00:20, 06:40, 12:40 et 18:40 UTC."),
      manifestCard,
      h("div", { class: "card" }, h("h3", {}, "Canyons ajoutés et catalogue"),
        h("dl", { class: "kv" },
          h("dt", {}, "Publiés"), h("dd", {}, String(p.publishedCanyons)), h("dt", {}, "Masqués"), h("dd", {}, String(p.hiddenCanyons)),
          h("dt", {}, "Dans le dépôt"), h("dd", {}, String(p.repoCanyons)),
          h("dt", {}, "Catalogue"), h("dd", {}, p.publicationUpToDate ? "à jour" : "reconstruit dans ≤ 10 min"),
          h("dt", {}, "Auteurs bloqués"), h("dd", {}, String(o.counts.blockedAuthors)))),
      h("div", { class: "card" }, h("h3", {}, "Stockage"),
        h("dl", { class: "kv" },
          h("dt", {}, "Base SQLite"), h("dd", {}, bytes(o.storage.databaseBytes)),
          o.storage.disk ? [h("dt", {}, "Disque libre"), h("dd", {}, `${bytes(o.storage.disk.free)} sur ${bytes(o.storage.disk.total)}`)] : null))),
    journalCard(o.journal),
    h("div", { class: "card" }, h("h3", {}, "Sessions ouvertes"),
      h("table", {}, h("tr", {}, h("th", {}, "Appareil"), h("th", {}, "Ouverte"), h("th", {}, "Dernière utilisation"), h("th", {}, "Expire au plus tard")), sessionRows),
      h("div", { class: "filters", style: "margin-top:12px" },
        button("Déconnecter les autres sessions", async () => { try { const r = await api("POST", "sessions/close-others"); toast(plural(r.closed, "session fermée", "sessions fermées") + "."); route(); } catch (e) { fail(e); } }, "btn", "x"),
        button("Se déconnecter", logout, "btn", "logout")),
      h("p", { class: "meta", style: "margin:10px 0 0" }, "Changer DC_ADMIN_TOKEN dans /srv/dc/env puis « docker compose up -d admin » ferme toutes les sessions. Après 10 jetons faux en une heure depuis une même adresse, cette adresse seule est bannie pendant une heure (une autre connexion, ou le tunnel SSH, reste possible).")),
    keysHint(),
  ];
}

// Start

async function boot() {
  try {
    state.status = await api("GET", "status");
  } catch (e) {
    if (e.status === 401 || e.status === 403) return renderLogin();
    document.getElementById("app").replaceChildren(h("div", { class: "login-wrap" }, h("div", { class: "login" }, brand(), h("div", { class: "notice danger" }, e.message), button("Réessayer", boot, "btn"))));
    return;
  }
  renderShell();
  await route();
}

setInterval(() => { if (state.el && document.visibilityState === "visible") refreshStatus(); }, 60000);
document.addEventListener("visibilitychange", () => { if (state.el && document.visibilityState === "visible") refreshStatus(); });
boot();
