"""Local Browser Admin Portal for ENT Prep Offline DRM, 6-Digit PINs & Licensing.

Runs strictly on loopback (`127.0.0.1:8765`) backed by the same `AdminVault` SQLite
database and `admin-tool/vault/` cryptographic keys as `admin_dashboard.py`.
"""

from __future__ import annotations

import argparse
import base64
import io
import json
import mimetypes
import threading
import webbrowser
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any
from urllib.parse import parse_qs, urlparse

import drm_crypto as dc
from admin_db import AdminVault, AuthorizationArtifacts


def _artifacts_to_dict(art: AuthorizationArtifacts) -> dict[str, Any]:
    qr_img = dc.render_qr_image(art.qr_payload, box_size=6)
    buf = io.BytesIO()
    qr_img.save(buf, format="PNG")
    qr_data_uri = "data:image/png;base64," + base64.b64encode(buf.getvalue()).decode("ascii")
    return {
        "license_id": art.license_id,
        "customer_id": art.customer_id,
        "purchase_id": art.purchase_id,
        "device_id": art.device_id,
        "license_epoch": art.license_epoch,
        "short_code": art.short_code,
        "pin_code": art.pin_code,
        "compact_token": art.compact_token,
        "license_json": art.license_json,
        "license_path": str(art.license_path),
        "qr_path": str(art.qr_path),
        "pack_path": str(art.pack_path) if art.pack_path else None,
        "bundle_path": str(art.bundle_path) if art.bundle_path else None,
        "qr_data_uri": qr_data_uri,
    }


PORTAL_HTML = r"""<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width, initial-scale=1" />
<title>ENT Prep — Admin Portal (6-Digit Activation & Offline DRM)</title>
<style>
  :root {
    --bg: #f4f7f6;
    --surface: #ffffff;
    --surface2: #f8fbfa;
    --primary: #0b6e5b;
    --primary-dark: #085244;
    --primary-soft: #e6f5f1;
    --border: #d7e2df;
    --text: #162421;
    --muted: #5a6d68;
    --danger: #b42318;
    --danger-soft: #fef3f2;
    --ok: #067647;
    --ok-soft: #ecfdf3;
    --mono: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  }
  * { box-sizing: border-box; }
  body {
    margin: 0;
    font-family: "Segoe UI", Roboto, system-ui, -apple-system, sans-serif;
    background: var(--bg);
    color: var(--text);
  }
  header {
    background: linear-gradient(120deg, var(--primary-dark), var(--primary));
    color: #fff;
    padding: 14px 22px;
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    box-shadow: 0 2px 8px rgba(0,0,0,.12);
  }
  header h1 { margin: 0; font-size: 18px; font-weight: 700; }
  header .sub { font-size: 12px; opacity: .88; margin-top: 2px; }
  .badge {
    background: rgba(255,255,255,.16);
    border: 1px solid rgba(255,255,255,.28);
    border-radius: 8px;
    padding: 6px 10px;
    font-family: var(--mono);
    font-size: 11px;
  }
  .tabs {
    display: flex;
    gap: 6px;
    padding: 12px 22px 0;
    border-bottom: 1px solid var(--border);
    background: var(--surface);
    overflow-x: auto;
  }
  .tab-btn {
    border: 1px solid transparent;
    border-bottom: none;
    background: transparent;
    padding: 10px 14px;
    font-size: 13px;
    font-weight: 600;
    color: var(--muted);
    border-radius: 10px 10px 0 0;
    cursor: pointer;
    white-space: nowrap;
  }
  .tab-btn.active {
    background: var(--bg);
    color: var(--primary-dark);
    border-color: var(--border);
  }
  main { max-width: 1320px; margin: 18px auto; padding: 0 18px 40px; }
  .panel { display: none; }
  .panel.active { display: block; }
  .grid-2 { display: grid; grid-template-columns: 440px 1fr; gap: 16px; align-items: start; }
  @media (max-width: 980px) { .grid-2 { grid-template-columns: 1fr; } }
  .card {
    background: var(--surface);
    border: 1px solid var(--border);
    border-radius: 14px;
    padding: 16px;
    margin-bottom: 14px;
    box-shadow: 0 1px 3px rgba(0,0,0,.03);
  }
  .card h2 { margin: 0 0 10px; font-size: 15px; color: var(--primary-dark); }
  label { display: block; font-size: 12px; font-weight: 600; color: var(--muted); margin: 8px 0 4px; }
  input, select, textarea {
    width: 100%;
    padding: 8px 10px;
    border: 1px solid var(--border);
    border-radius: 8px;
    font-size: 13px;
    font-family: inherit;
    background: #fff;
  }
  textarea { font-family: var(--mono); font-size: 12px; }
  .row { display: flex; gap: 8px; align-items: center; }
  .row > * { flex: 1; }
  .btn {
    border: 1px solid var(--border);
    background: #fff;
    color: var(--text);
    padding: 8px 13px;
    border-radius: 8px;
    font-size: 13px;
    font-weight: 600;
    cursor: pointer;
    flex: 0 0 auto;
    text-decoration: none;
    display: inline-flex;
    align-items: center;
    gap: 6px;
  }
  .btn:hover { background: var(--surface2); }
  .btn-primary { background: var(--primary); color: #fff; border-color: var(--primary); }
  .btn-primary:hover { background: var(--primary-dark); }
  .btn-danger { background: var(--danger); color: #fff; border-color: var(--danger); }
  .pin-display {
    text-align: center;
    background: var(--primary-soft);
    border: 2px dashed var(--primary);
    border-radius: 12px;
    padding: 14px;
    margin: 10px 0;
  }
  .pin-digits {
    font-family: var(--mono);
    font-size: 36px;
    font-weight: 800;
    letter-spacing: 6px;
    color: var(--primary-dark);
  }
  table { width: 100%; border-collapse: collapse; font-size: 12px; }
  th, td {
    text-align: left;
    padding: 8px 8px;
    border-bottom: 1px solid var(--border);
    vertical-align: top;
  }
  th { color: var(--muted); font-weight: 700; background: var(--surface2); }
  tr.selectable { cursor: pointer; }
  tr.selectable:hover, tr.selected { background: var(--primary-soft); }
  .pill {
    display: inline-block;
    padding: 2px 8px;
    border-radius: 999px;
    font-size: 11px;
    font-weight: 700;
  }
  .pill-ok { background: var(--ok-soft); color: var(--ok); }
  .pill-warn { background: #fffaeb; color: #b54708; }
  .pill-bad { background: var(--danger-soft); color: var(--danger); }
  .banner {
    padding: 10px 14px;
    border-radius: 10px;
    margin-bottom: 14px;
    font-size: 13px;
    display: none;
  }
  .banner.ok { display: block; background: var(--ok-soft); color: var(--ok); border: 1px solid #abefc6; }
  .banner.err { display: block; background: var(--danger-soft); color: var(--danger); border: 1px solid #fecdca; }
  .mono { font-family: var(--mono); }
  .muted { color: var(--muted); font-size: 12px; }
  .qr-img { width: 210px; height: 210px; border: 1px solid var(--border); border-radius: 10px; background: #fff; padding: 6px; image-rendering: pixelated; }
</style>
</head>
<body>
<header>
  <div>
    <h1>ENT Prep — Offline Admin Portal</h1>
    <div class="sub">NayaPay 03183515739 • 6-Digit Activation • Ed25519 Signed Licenses • 100% Local Vault</div>
  </div>
  <div class="badge" id="hdr-badges">Loading key fingerprints...</div>
</header>

<nav class="tabs">
  <button class="tab-btn active" onclick="showTab('pin', this)">1. Quick 6-Digit Code (NayaPay)</button>
  <button class="tab-btn" onclick="showTab('inbox', this)">2. QR / File Requests Inbox</button>
  <button class="tab-btn" onclick="showTab('customers', this)">3. Customers & Purchases</button>
  <button class="tab-btn" onclick="showTab('transfer', this)">4. Device Replacement</button>
  <button class="tab-btn" onclick="showTab('keys', this)">5. Signing Keys & Audit Log</button>
</nav>

<main>
  <div id="status-banner" class="banner"></div>

  <!-- TAB 1: QUICK 6-DIGIT CODE -->
  <section id="tab-pin" class="panel active">
    <div class="grid-2">
      <div>
        <div class="card">
          <h2>Generate 6-Digit Activation Code</h2>
          <p class="muted" style="margin:0 0 8px;">Verify student's NayaPay receipt sent to <b>03183515739</b>, paste their Short Device Code, and click Generate.</p>
          <label>Student Short Device Code * (e.g. ENT-4F9A-1C20-C1-B7)</label>
          <div class="row">
            <input id="pin-short" placeholder="ENT-XXXX-XXXX-C1-XX or 8+ hex Device ID" class="mono" onblur="autoParseShortCode(true)" />
            <button class="btn" type="button" onclick="autoParseShortCode(false)">Parse</button>
          </div>
          <div class="row">
            <div>
              <label>Product Module</label>
              <select id="pin-product">
                <option value="ENT-PREP-COMPLETE">ENT-PREP-COMPLETE (1,434 MCQs)</option>
                <option value="ENT-PREP-EAR">ENT-PREP-EAR (Ear • 437)</option>
                <option value="ENT-PREP-NOSE">ENT-PREP-NOSE (Nose • 382)</option>
                <option value="ENT-PREP-THROAT">ENT-PREP-THROAT (Throat • 615)</option>
              </select>
            </div>
            <div style="max-width:100px;">
              <label>Epoch</label>
              <input id="pin-epoch" type="number" min="1" value="1" />
            </div>
          </div>
          <div class="row">
            <div>
              <label>Student Name</label>
              <input id="pin-name" placeholder="Dr. Sara / Student Name" />
            </div>
            <div>
              <label>WhatsApp / Contact</label>
              <input id="pin-contact" placeholder="03xx-xxxxxxx" />
            </div>
          </div>
          <div class="row">
            <div>
              <label>Amount Paid</label>
              <input id="pin-amount" value="2500 PKR" />
            </div>
            <div>
              <label>Payment Method</label>
              <input id="pin-method" value="NayaPay" />
            </div>
          </div>
          <label>NayaPay Receipt / Txn Ref *</label>
          <input id="pin-ref" placeholder="e.g. NP-884120 or WhatsApp receipt ref" />
          <div style="margin-top:12px;">
            <button class="btn btn-primary" style="width:100%; justify-content:center;" onclick="generatePin()">Verify Payment & Generate 6-Digit Code</button>
          </div>
        </div>

        <div class="card">
          <h2>Issued 6-Digit Code</h2>
          <div class="pin-display">
            <div class="pin-digits" id="out-pin">------</div>
            <div class="muted mono" id="out-short">Enter student Short Code above</div>
          </div>
          <div class="row" style="margin-bottom:8px;">
            <button class="btn btn-primary" onclick="copyText(lastPin?.pin_code || '', '6-digit code copied')">Copy 6-Digit Code</button>
            <button class="btn" onclick="copyText(lastPin?.whatsapp_reply || '', 'WhatsApp reply copied')">Copy WhatsApp Reply</button>
          </div>
          <textarea id="out-wa-reply" rows="4" readonly placeholder="WhatsApp reply template appears here..."></textarea>
        </div>
      </div>

      <div class="card">
        <div class="row" style="justify-content:space-between; margin-bottom:8px;">
          <h2 style="margin:0;">Issued 6-Digit Activation History</h2>
          <button class="btn" onclick="refreshAll()">Refresh</button>
        </div>
        <div style="overflow-x:auto;">
          <table>
            <thead>
              <tr><th>Issued</th><th>6-Digit PIN</th><th>Short Code</th><th>Product</th><th>Student</th><th>Receipt Ref</th></tr>
            </thead>
            <tbody id="tbl-pins"></tbody>
          </table>
        </div>
      </div>
    </div>
  </section>

  <!-- TAB 2: INBOX -->
  <section id="tab-inbox" class="panel">
    <div class="card">
      <h2>Import Student Activation Request (JSON file or ENTREQ1 / ENTREQZ1 token)</h2>
      <div class="row">
        <input id="in-req-token" class="mono" placeholder="Paste ENTREQ1:... or ENTREQZ1:... token or JSON..." />
        <button class="btn btn-primary" onclick="importRequestToken()">Import Token</button>
        <input id="in-req-file" type="file" accept=".json,.entreq,.txt" style="max-width:230px;" onchange="importRequestFile(this)" />
      </div>
    </div>
    <div class="grid-2">
      <div class="card">
        <div class="row" style="justify-content:space-between; margin-bottom:8px;">
          <h2 style="margin:0;">Requests Inbox</h2>
          <select id="inbox-filter" style="max-width:140px;" onchange="loadRequests()">
            <option value="ALL">ALL</option>
            <option value="PENDING">PENDING</option>
            <option value="APPROVED">APPROVED</option>
            <option value="REJECTED">REJECTED</option>
          </select>
        </div>
        <table>
          <thead><tr><th>Request ID</th><th>Customer</th><th>Product</th><th>Payment</th><th>Status</th></tr></thead>
          <tbody id="tbl-reqs"></tbody>
        </table>
      </div>

      <div>
        <div class="card">
          <h2>Selected Request & Manual Payment Verification</h2>
          <pre id="req-detail" class="mono muted" style="white-space:pre-wrap; background:var(--surface2); padding:10px; border-radius:8px; border:1px solid var(--border); min-height:90px;">Select a request row on the left.</pre>
          <div class="row">
            <div><label>Customer Name</label><input id="rq-name" /></div>
            <div><label>Contact</label><input id="rq-contact" /></div>
          </div>
          <div class="row">
            <div><label>Amount Paid</label><input id="rq-amount" /></div>
            <div><label>Method</label><input id="rq-method" /></div>
          </div>
          <div class="row">
            <div><label>Receipt / Txn Ref *</label><input id="rq-ref" /></div>
            <div><label>Replace Purchase ID (optional)</label><input id="rq-replace-pid" /></div>
          </div>
          <div class="row" style="margin-top:12px;">
            <button class="btn" onclick="verifyReqPayment()">1. Verify Payment</button>
            <button class="btn btn-primary" onclick="approveReq()">2. Approve & Sign License</button>
            <button class="btn btn-danger" onclick="rejectReq()">Reject</button>
          </div>
        </div>

        <div class="card" id="req-export-card" style="display:none;">
          <h2>Signed License Export, 6-Digit PIN & QR Code</h2>
          <div class="row" style="align-items:flex-start;">
            <div style="flex:1;">
              <p class="mono" id="exp-summary" style="font-size:12px; margin-top:0;"></p>
              <div class="row" style="flex-wrap:wrap; margin-bottom:8px;">
                <a id="dl-bundle" class="btn btn-primary" href="#" download>Download .entbundle</a>
                <a id="dl-lic" class="btn" href="#" download>Download .entlic</a>
                <a id="dl-qr" class="btn" href="#" download>Download QR PNG</a>
                <button class="btn" onclick="copyText(lastArtifacts?.pin_code || '', '6-digit PIN copied')">Copy 6-Digit PIN</button>
                <button class="btn" onclick="copyText(lastArtifacts?.compact_token || '', 'ENTLIC1 token copied')">Copy ENTLIC1</button>
              </div>
              <textarea id="exp-token" rows="4" readonly></textarea>
            </div>
            <img id="exp-qr-img" class="qr-img" alt="License QR" />
          </div>
        </div>
      </div>
    </div>
  </section>

  <!-- TAB 3: CUSTOMERS & PURCHASES -->
  <section id="tab-customers" class="panel">
    <div class="grid-2">
      <div>
        <div class="card">
          <h2>Add Customer (Generates Unique AES-256 CEK)</h2>
          <label>Full Name *</label><input id="cust-name" />
          <label>Email</label><input id="cust-email" />
          <label>Phone / Ref</label><input id="cust-phone" />
          <button class="btn btn-primary" style="margin-top:10px; width:100%; justify-content:center;" onclick="createCustomer()">Create Customer + CEK</button>
        </div>
        <div class="card">
          <h2>Customer Records</h2>
          <table>
            <thead><tr><th>ID</th><th>Name</th><th>CEK FP</th><th>Verified</th><th>Devices</th></tr></thead>
            <tbody id="tbl-custs"></tbody>
          </table>
        </div>
      </div>
      <div>
        <div class="card">
          <h2>Record One-Time Lifetime Purchase</h2>
          <div id="sel-cust-lbl" class="muted" style="margin-bottom:6px;">Select a customer on the left first.</div>
          <div class="row">
            <div><label>Amount</label><input id="pur-amount" value="2500 PKR" /></div>
            <div><label>Payment Ref</label><input id="pur-ref" /></div>
          </div>
          <div class="row" style="margin-top:8px;">
            <label><input type="checkbox" id="pur-ear" checked style="width:auto;" /> Ear (437)</label>
            <label><input type="checkbox" id="pur-nose" checked style="width:auto;" /> Nose (382)</label>
            <label><input type="checkbox" id="pur-throat" checked style="width:auto;" /> Throat (615)</label>
            <label><input type="checkbox" id="pur-ver" checked style="width:auto;" /> Verified</label>
          </div>
          <button class="btn btn-primary" style="margin-top:10px;" onclick="addPurchase()">Add Lifetime Purchase</button>
        </div>
        <div class="card">
          <h2>Purchases & Bound Devices</h2>
          <table>
            <thead><tr><th>Purchase ID</th><th>Subjects</th><th>Amount</th><th>Ref</th><th>Verified</th><th>Action</th></tr></thead>
            <tbody id="tbl-purs"></tbody>
          </table>
          <pre id="cust-devices" class="mono muted" style="white-space:pre-wrap; margin-top:10px;"></pre>
        </div>
      </div>
    </div>
  </section>

  <!-- TAB 4: DEVICE REPLACEMENT -->
  <section id="tab-transfer" class="panel">
    <div class="card">
      <h2>Replace / Transfer Student Device</h2>
      <div id="rep-target-lbl" class="muted" style="margin-bottom:8px;">Selected Purchase: None (select a purchase row in Tab 3)</div>
      <div class="row">
        <div><label>Replacement Reason</label><input id="rep-reason" value="Phone upgraded / damaged" /></div>
        <div style="padding-top:22px;"><label style="margin:0;"><input type="checkbox" id="rep-rotate" style="width:auto;" /> Rotate Customer CEK &amp; re-encrypt .entpack</label></div>
      </div>
      <label>New Device Request (.json, ENTREQ1, or ENTREQZ1)</label>
      <textarea id="rep-req" rows="5"></textarea>
      <button class="btn btn-primary" style="margin-top:10px;" onclick="replaceDevice()">Revoke Old Device &amp; Reissue Signed License</button>
      <pre id="rep-out" class="mono muted" style="white-space:pre-wrap; margin-top:12px;"></pre>
    </div>
  </section>

  <!-- TAB 5: KEYS & AUDIT -->
  <section id="tab-keys" class="panel">
    <div class="card">
      <h2>Ed25519 Signing Key &amp; 6-Digit Bundled Vault Config</h2>
      <pre id="key-info" class="mono muted" style="white-space:pre-wrap; background:var(--surface2); padding:10px; border-radius:8px; border:1px solid var(--border);"></pre>
      <div class="row" style="flex-wrap:wrap;">
        <button class="btn btn-primary" onclick="syncPubKey()">Sync ONLY Ed25519 Public Key to APK</button>
        <button class="btn" onclick="syncPinVault()">Rebuild &amp; Sync 6-Digit APK Vault</button>
        <button class="btn" onclick="loadKeysAndAudit()">Refresh Audit Log</button>
      </div>
    </div>
    <div class="card">
      <h2>Security Audit Log</h2>
      <pre id="audit-log" class="mono muted" style="white-space:pre-wrap; max-height:380px; overflow:auto;"></pre>
    </div>
  </section>
</main>

<script>
let lastPin = null;
let lastArtifacts = null;
let selectedRequestId = null;
let selectedCustomerId = null;
let selectedPurchaseId = null;

function esc(s) {
  return String(s ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
}
function fmtTs(ms) {
  if (!ms) return '-';
  return new Date(ms).toLocaleString();
}
function showBanner(isErr, msg) {
  const el = document.getElementById('status-banner');
  el.className = 'banner ' + (isErr ? 'err' : 'ok');
  el.textContent = msg;
}
function showTab(name, btn) {
  document.querySelectorAll('.panel').forEach(p => p.classList.remove('active'));
  document.querySelectorAll('.tab-btn').forEach(b => b.classList.remove('active'));
  document.getElementById('tab-' + name).classList.add('active');
  if (btn) btn.classList.add('active');
}
async function api(path, method = 'GET', body = null) {
  const opts = { method, headers: {} };
  if (body !== null) {
    opts.headers['Content-Type'] = 'application/json';
    opts.body = JSON.stringify(body);
  }
  const r = await fetch(path, opts);
  const data = await r.json();
  if (!r.ok || data.error) throw new Error(data.error || ('HTTP ' + r.status));
  return data;
}
async function copyText(text, label) {
  if (!text) return showBanner(true, 'Nothing to copy yet.');
  await navigator.clipboard.writeText(text);
  showBanner(false, label);
}

async function autoParseShortCode(silent) {
  const raw = document.getElementById('pin-short').value.trim();
  if (!raw) return;
  try {
    const res = await api('/api/pin/parse', 'POST', {
      raw,
      default_product_id: document.getElementById('pin-product').value,
      default_epoch: Number(document.getElementById('pin-epoch').value || 1),
    });
    document.getElementById('pin-short').value = res.short_code;
    document.getElementById('pin-product').value = res.product_id;
    document.getElementById('pin-epoch').value = res.epoch;
    if (res.default_amount) document.getElementById('pin-amount').value = res.default_amount;
    if (!silent) showBanner(false, 'Parsed Short Code: ' + res.short_code);
  } catch (e) {
    if (!silent) showBanner(true, e.message);
  }
}

async function generatePin() {
  try {
    const raw = document.getElementById('pin-short').value.trim();
    const res = await api('/api/pin/generate', 'POST', {
      short_code: raw,
      product_id: raw.toUpperCase().startsWith('ENT-') ? null : document.getElementById('pin-product').value,
      epoch: raw.toUpperCase().startsWith('ENT-') ? null : Number(document.getElementById('pin-epoch').value || 1),
      customer_name: document.getElementById('pin-name').value,
      customer_contact: document.getElementById('pin-contact').value,
      amount_paid: document.getElementById('pin-amount').value,
      payment_method: document.getElementById('pin-method').value,
      payment_reference: document.getElementById('pin-ref').value,
    });
    lastPin = res;
    document.getElementById('pin-short').value = res.short_code;
    document.getElementById('pin-product').value = res.product_id;
    document.getElementById('pin-epoch').value = res.license_epoch;
    document.getElementById('out-pin').textContent = res.pin_code;
    document.getElementById('out-short').textContent = res.short_code + ' • ' + res.product_id;
    document.getElementById('out-wa-reply').value = res.whatsapp_reply;
    showBanner(false, 'Generated 6-digit code ' + res.pin_code + ' for ' + res.short_code);
    await refreshAll();
  } catch (e) { showBanner(true, e.message); }
}

async function loadPins() {
  const rows = await api('/api/pins');
  document.getElementById('tbl-pins').innerHTML = rows.map(r =>
    `<tr><td>${esc(fmtTs(r.created_at_ms))}</td><td class="mono"><b>${esc(r.pin_code)}</b></td><td class="mono">${esc(r.short_code)}</td><td>${esc(r.product_id)}</td><td>${esc(r.customer_name)}</td><td>${esc(r.payment_reference)}</td></tr>`
  ).join('') || '<tr><td colspan="6" class="muted">No 6-digit codes issued yet.</td></tr>';
}

async function importRequestToken() {
  try {
    const raw = document.getElementById('in-req-token').value.trim();
    const r = await api('/api/requests/import', 'POST', { raw });
    document.getElementById('in-req-token').value = '';
    selectedRequestId = r.request_id;
    await refreshAll();
    selectRequest(r.request_id);
    showBanner(false, 'Imported request ' + r.request_id);
  } catch (e) { showBanner(true, e.message); }
}

function importRequestFile(input) {
  const f = input.files && input.files[0];
  if (!f) return;
  const reader = new FileReader();
  reader.onload = async () => {
    try {
      const r = await api('/api/requests/import', 'POST', { raw: reader.result });
      selectedRequestId = r.request_id;
      await refreshAll();
      selectRequest(r.request_id);
      showBanner(false, 'Imported ' + f.name + ' (' + r.request_id + ')');
    } catch (e) { showBanner(true, e.message); }
  };
  reader.readAsText(f);
}

let cachedRequests = [];
async function loadRequests() {
  const st = document.getElementById('inbox-filter').value;
  cachedRequests = await api('/api/requests?status=' + encodeURIComponent(st));
  document.getElementById('tbl-reqs').innerHTML = cachedRequests.map(r => {
    const cls = r.request_id === selectedRequestId ? 'selectable selected' : 'selectable';
    const stPill = r.status === 'APPROVED' ? 'pill-ok' : (r.status === 'REJECTED' ? 'pill-bad' : 'pill-warn');
    const payPill = r.payment_verified ? 'pill-ok' : 'pill-warn';
    return `<tr class="${cls}" onclick="selectRequest('${esc(r.request_id)}')">
      <td class="mono">${esc(r.request_id)}</td><td>${esc(r.customer_name)}</td><td>${esc(r.product_id)}</td>
      <td><span class="pill ${payPill}">${r.payment_verified ? 'VERIFIED' : 'UNVERIFIED'}</span></td>
      <td><span class="pill ${stPill}">${esc(r.status)}</span></td></tr>`;
  }).join('') || '<tr><td colspan="5" class="muted">No requests yet.</td></tr>';
}

function selectRequest(rid) {
  selectedRequestId = rid;
  const r = cachedRequests.find(x => x.request_id === rid);
  if (!r) return;
  loadRequests();
  document.getElementById('req-detail').textContent =
    `Request ID   : ${r.request_id} [ECDSA Keystore Signature VERIFIED]\n` +
    `Status       : ${r.status}${r.status === 'REJECTED' ? ' (' + r.rejection_reason + ')' : ''}\n` +
    `Product ID   : ${r.product_id} | Pack: ${r.content_package_id}\n` +
    `Device ID    : ${r.device_id} (${r.device_label})\n` +
    `Customer     : ${r.customer_id || '(Auto-created on approve)'}\n` +
    `Issued Lic   : ${r.license_id || '-'}`;
  document.getElementById('rq-name').value = r.customer_name || '';
  document.getElementById('rq-contact').value = r.customer_contact || '';
  document.getElementById('rq-amount').value = r.amount_paid || '2500 PKR';
  document.getElementById('rq-method').value = r.payment_method || 'NayaPay';
  document.getElementById('rq-ref').value = r.payment_reference || '';
}

async function verifyReqPayment() {
  if (!selectedRequestId) return showBanner(true, 'Select an activation request first.');
  try {
    await api('/api/requests/verify', 'POST', {
      request_id: selectedRequestId,
      customer_name: document.getElementById('rq-name').value,
      customer_contact: document.getElementById('rq-contact').value,
      amount_paid: document.getElementById('rq-amount').value,
      payment_method: document.getElementById('rq-method').value,
      payment_reference: document.getElementById('rq-ref').value,
    });
    await refreshAll();
    selectRequest(selectedRequestId);
    showBanner(false, 'Payment verified for ' + selectedRequestId);
  } catch (e) { showBanner(true, e.message); }
}

async function approveReq() {
  if (!selectedRequestId) return showBanner(true, 'Select an activation request first.');
  try {
    const res = await api('/api/requests/approve', 'POST', {
      request_id: selectedRequestId,
      replace_existing_purchase_id: document.getElementById('rq-replace-pid').value.trim() || null,
    });
    showArtifacts(res);
    await refreshAll();
    selectRequest(selectedRequestId);
    showBanner(false, 'Approved & signed license ' + res.license_id + ' (6-Digit PIN: ' + res.pin_code + ')');
  } catch (e) { showBanner(true, e.message); }
}

async function rejectReq() {
  if (!selectedRequestId) return showBanner(true, 'Select an activation request first.');
  const reason = prompt('Rejection reason for ' + selectedRequestId + ':', 'Payment reference unverified');
  if (reason === null) return;
  try {
    await api('/api/requests/reject', 'POST', { request_id: selectedRequestId, reason });
    await refreshAll();
    selectRequest(selectedRequestId);
    showBanner(false, 'Rejected request ' + selectedRequestId);
  } catch (e) { showBanner(true, e.message); }
}

function showArtifacts(res) {
  lastArtifacts = res;
  document.getElementById('req-export-card').style.display = 'block';
  document.getElementById('exp-summary').textContent =
    `6-Digit PIN: ${res.pin_code} (${res.short_code}) • License: ${res.license_id} • Epoch ${res.license_epoch}`;
  document.getElementById('exp-token').value = res.compact_token;
  document.getElementById('exp-qr-img').src = res.qr_data_uri;
  document.getElementById('dl-lic').href = '/api/export?path=' + encodeURIComponent(res.license_path);
  document.getElementById('dl-qr').href = '/api/export?path=' + encodeURIComponent(res.qr_path);
  const b = document.getElementById('dl-bundle');
  if (res.bundle_path) {
    b.style.display = 'inline-flex';
    b.href = '/api/export?path=' + encodeURIComponent(res.bundle_path);
  } else {
    b.style.display = 'none';
  }
}

async function loadCustomers() {
  const rows = await api('/api/customers');
  document.getElementById('tbl-custs').innerHTML = rows.map(c =>
    `<tr class="selectable ${c.customer_id === selectedCustomerId ? 'selected' : ''}" onclick="selectCustomer('${esc(c.customer_id)}')">
      <td class="mono">${esc(c.customer_id)}</td><td>${esc(c.full_name)}</td><td class="mono">${esc(c.cek_sha256_prefix)}</td>
      <td>${c.verified_purchases}/${c.purchase_count}</td><td>${c.active_devices}</td></tr>`
  ).join('') || '<tr><td colspan="5" class="muted">No customers yet.</td></tr>';
}

async function selectCustomer(cid) {
  selectedCustomerId = cid;
  await loadCustomers();
  const det = await api('/api/customers/detail?customer_id=' + encodeURIComponent(cid));
  const c = det.customer;
  document.getElementById('sel-cust-lbl').textContent = `Customer: ${c.full_name} (${c.customer_id}) • CEK: ${c.cek_sha256_prefix}`;
  document.getElementById('tbl-purs').innerHTML = det.purchases.map(p => {
    const subs = JSON.parse(p.purchased_subjects_json || '[]').join(', ');
    return `<tr class="selectable ${p.purchase_id === selectedPurchaseId ? 'selected' : ''}" onclick="selectPurchase('${esc(p.purchase_id)}')">
      <td class="mono">${esc(p.purchase_id)}</td><td>${esc(subs)}</td><td>${esc(p.amount_paid)}</td><td>${esc(p.payment_reference)}</td>
      <td>${p.payment_verified ? '<span class="pill pill-ok">YES</span>' : '<span class="pill pill-warn">PENDING</span>'}</td>
      <td>${p.payment_verified ? '-' : `<button class="btn" onclick="verifyPurchase(event, '${esc(p.purchase_id)}')">Verify</button>`}</td></tr>`;
  }).join('') || '<tr><td colspan="6" class="muted">No purchases yet.</td></tr>';
  document.getElementById('cust-devices').textContent =
    '=== BOUND & REPLACED DEVICES ===\n' +
    det.devices.map(d => `- ${d.device_id} (${d.device_label}) | ${d.status}`).join('\n') +
    '\n\n=== ISSUED LICENSES ===\n' +
    det.licenses.map(l => `- ${l.license_id} | epoch=${l.license_epoch} | ${l.status}`).join('\n');
}

function selectPurchase(pid) {
  selectedPurchaseId = pid;
  document.getElementById('rep-target-lbl').textContent = `Selected Purchase: ${pid} (Customer ${selectedCustomerId})`;
  selectCustomer(selectedCustomerId);
}

async function createCustomer() {
  try {
    const res = await api('/api/customers', 'POST', {
      full_name: document.getElementById('cust-name').value,
      email: document.getElementById('cust-email').value,
      phone: document.getElementById('cust-phone').value,
    });
    document.getElementById('cust-name').value = '';
    document.getElementById('cust-email').value = '';
    document.getElementById('cust-phone').value = '';
    await refreshAll();
    await selectCustomer(res.customer_id);
    showBanner(false, 'Created customer ' + res.customer_id);
  } catch (e) { showBanner(true, e.message); }
}

async function addPurchase() {
  if (!selectedCustomerId) return showBanner(true, 'Select a customer first.');
  const subjects = [];
  if (document.getElementById('pur-ear').checked) subjects.push('Ear');
  if (document.getElementById('pur-nose').checked) subjects.push('Nose');
  if (document.getElementById('pur-throat').checked) subjects.push('Throat');
  try {
    const res = await api('/api/purchases', 'POST', {
      customer_id: selectedCustomerId,
      amount_paid: document.getElementById('pur-amount').value,
      payment_reference: document.getElementById('pur-ref').value,
      subjects,
      verified: document.getElementById('pur-ver').checked,
    });
    selectedPurchaseId = res.purchase_id;
    await refreshAll();
    await selectCustomer(selectedCustomerId);
    showBanner(false, 'Added purchase ' + res.purchase_id);
  } catch (e) { showBanner(true, e.message); }
}

async function verifyPurchase(evt, pid) {
  evt.stopPropagation();
  try {
    await api('/api/purchases/verify', 'POST', { purchase_id: pid, payment_reference: document.getElementById('pur-ref').value || null });
    await selectCustomer(selectedCustomerId);
    showBanner(false, 'Verified payment for ' + pid);
  } catch (e) { showBanner(true, e.message); }
}

async function replaceDevice() {
  if (!selectedPurchaseId) return showBanner(true, 'Select a purchase in Tab 3 first.');
  try {
    const res = await api('/api/replace', 'POST', {
      purchase_id: selectedPurchaseId,
      raw_request: document.getElementById('rep-req').value,
      reason: document.getElementById('rep-reason').value,
      rotate_cek: document.getElementById('rep-rotate').checked,
    });
    document.getElementById('rep-out').textContent =
      `Replaced -> ${res.license_id} (Epoch ${res.license_epoch})\n` +
      `6-Digit PIN: ${res.pin_code} (${res.short_code})\n` +
      `Bundle: ${res.bundle_path || '-'}`;
    await refreshAll();
    showBanner(false, 'Reissued license ' + res.license_id + ' (6-Digit PIN: ' + res.pin_code + ')');
  } catch (e) { showBanner(true, e.message); }
}

async function loadKeysAndAudit() {
  const data = await api('/api/keys');
  document.getElementById('hdr-badges').textContent =
    `Ed25519 FP: ${data.ed25519.fingerprint}  |  6-Digit PIN FP: ${data.pin.fingerprint}`;
  document.getElementById('key-info').textContent =
    `Ed25519 Public Key (B64): ${data.ed25519.public_key_b64}\n` +
    `Ed25519 Fingerprint      : ${data.ed25519.fingerprint}\n` +
    `Private Key (Admin Only) : ${data.ed25519.private_key_path}\n` +
    `6-Digit PIN Config FP    : ${data.pin.fingerprint}\n` +
    `Exports Directory        : ${data.exports_dir}`;
  document.getElementById('audit-log').textContent = data.audit.map(ev =>
    `[${fmtTs(ev.created_at_ms)}] ${ev.action.padEnd(24)} | ${(ev.customer_id || '-').padEnd(14)} | ${ev.details}`
  ).join('\n');
}

async function syncPubKey() {
  try {
    const r = await api('/api/keys/sync-ed25519', 'POST', {});
    await loadKeysAndAudit();
    showBanner(false, 'Synced Ed25519 public key (' + r.fingerprint + ') to Android APK config.');
  } catch (e) { showBanner(true, e.message); }
}

async function syncPinVault() {
  try {
    const r = await api('/api/keys/sync-pin-vault', 'POST', {});
    await loadKeysAndAudit();
    showBanner(false, 'Built bundled encrypted vault (' + r.asset_count + ' assets) & synced PinVaultConfig.kt.');
  } catch (e) { showBanner(true, e.message); }
}

async function refreshAll() {
  await Promise.all([loadPins(), loadRequests(), loadCustomers(), loadKeysAndAudit()]);
}
refreshAll().catch(e => showBanner(true, e.message));
</script>
</body>
</html>
"""


def make_handler(vault: AdminVault) -> type[BaseHTTPRequestHandler]:
    class AdminPortalHandler(BaseHTTPRequestHandler):
        def log_message(self, format: str, *args: Any) -> None:
            return  # keep background stdout quiet

        def _send_json(self, payload: Any, status: int = HTTPStatus.OK) -> None:
            raw = json.dumps(payload, ensure_ascii=False).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(raw)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(raw)

        def _send_html(self, html: str) -> None:
            raw = html.encode("utf-8")
            self.send_response(HTTPStatus.OK)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(raw)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(raw)

        def _read_json_body(self) -> dict[str, Any]:
            length = int(self.headers.get("Content-Length", "0"))
            raw = self.rfile.read(length) if length > 0 else b"{}"
            return json.loads(raw.decode("utf-8"))

        def do_GET(self) -> None:
            try:
                parsed = urlparse(self.path)
                path = parsed.path
                qs = parse_qs(parsed.query)

                if path in ("/", "/index.html"):
                    self._send_html(PORTAL_HTML)
                elif path == "/api/pins":
                    self._send_json(vault.list_pin_activations())
                elif path == "/api/requests":
                    status_filter = qs.get("status", ["ALL"])[0]
                    self._send_json(vault.list_activation_requests(status_filter))
                elif path == "/api/customers":
                    self._send_json(vault.list_customers_summary())
                elif path == "/api/customers/detail":
                    cid = qs.get("customer_id", [""])[0]
                    self._send_json(vault.get_customer_details(cid))
                elif path == "/api/keys":
                    self._send_json({
                        "ed25519": vault.ensure_signing_keys(sync_android_kt=False),
                        "pin": vault.ensure_pin_keys(sync_android=False),
                        "exports_dir": str(vault.exports_dir),
                        "audit": vault.list_audit_log(120),
                    })
                elif path == "/api/export":
                    rel_or_abs = qs.get("path", [""])[0]
                    target = Path(rel_or_abs).resolve()
                    exports_root = vault.exports_dir.resolve()
                    if exports_root not in target.parents or not target.is_file():
                        self._send_json({"error": "File not found in exports directory"}, HTTPStatus.NOT_FOUND)
                        return
                    data = target.read_bytes()
                    ctype, _ = mimetypes.guess_type(str(target))
                    self.send_response(HTTPStatus.OK)
                    self.send_header("Content-Type", ctype or "application/octet-stream")
                    self.send_header("Content-Disposition", f'attachment; filename="{target.name}"')
                    self.send_header("Content-Length", str(len(data)))
                    self.end_headers()
                    self.wfile.write(data)
                else:
                    self._send_json({"error": "Not found"}, HTTPStatus.NOT_FOUND)
            except Exception as exc:
                self._send_json({"error": str(exc)}, HTTPStatus.BAD_REQUEST)

        def do_POST(self) -> None:
            try:
                path = urlparse(self.path).path
                body = self._read_json_body()

                if path == "/api/pin/parse":
                    res = dc.parse_short_request_code(
                        body["raw"],
                        default_product_id=body.get("default_product_id") or "ENT-PREP-COMPLETE",
                        default_epoch=int(body.get("default_epoch") or 1),
                    )
                    prod = dc.PRODUCT_CATALOG.get(res["product_id"], {})
                    res["default_amount"] = prod.get("default_amount", "2500 PKR")
                    self._send_json(res)
                elif path == "/api/pin/generate":
                    res = vault.issue_pin_activation(
                        body["short_code"],
                        payment_reference=body.get("payment_reference", ""),
                        customer_name=body.get("customer_name", "NayaPay Student"),
                        customer_contact=body.get("customer_contact", ""),
                        amount_paid=body.get("amount_paid"),
                        payment_method=body.get("payment_method", "NayaPay"),
                        product_id=body.get("product_id"),
                        epoch=body.get("epoch"),
                    )
                    self._send_json(res)
                elif path == "/api/requests/import":
                    self._send_json(vault.import_activation_request(body["raw"]))
                elif path == "/api/requests/verify":
                    self._send_json(vault.verify_request_payment(
                        body["request_id"],
                        amount_paid=body.get("amount_paid", "2500 PKR"),
                        payment_method=body.get("payment_method", "NayaPay"),
                        payment_reference=body.get("payment_reference", ""),
                        customer_name=body.get("customer_name"),
                        customer_contact=body.get("customer_contact"),
                    ))
                elif path == "/api/requests/approve":
                    art = vault.approve_activation_request(
                        body["request_id"],
                        replace_existing_purchase_id=body.get("replace_existing_purchase_id"),
                    )
                    self._send_json(_artifacts_to_dict(art))
                elif path == "/api/requests/reject":
                    self._send_json(vault.reject_activation_request(
                        body["request_id"], body.get("reason", "Rejected by admin")
                    ))
                elif path == "/api/customers":
                    cid = vault.create_customer(
                        body.get("full_name", ""),
                        body.get("email", ""),
                        body.get("phone", ""),
                    )
                    self._send_json({"customer_id": cid})
                elif path == "/api/purchases":
                    pid = vault.create_purchase(
                        body["customer_id"],
                        amount_paid=body.get("amount_paid", "2500 PKR"),
                        payment_reference=body.get("payment_reference", ""),
                        purchased_subjects=body.get("subjects"),
                        verified=bool(body.get("verified", True)),
                    )
                    self._send_json({"purchase_id": pid})
                elif path == "/api/purchases/verify":
                    vault.verify_payment(body["purchase_id"], body.get("payment_reference"))
                    self._send_json({"ok": True})
                elif path == "/api/replace":
                    art = vault.replace_device_and_reissue(
                        body["purchase_id"],
                        body["raw_request"],
                        reason=body.get("reason", "Device replacement"),
                        rotate_cek=bool(body.get("rotate_cek", False)),
                    )
                    self._send_json(_artifacts_to_dict(art))
                elif path == "/api/keys/sync-ed25519":
                    self._send_json(vault.ensure_signing_keys(sync_android_kt=True))
                elif path == "/api/keys/sync-pin-vault":
                    self._send_json(vault.ensure_pin_keys(sync_android=True))
                else:
                    self._send_json({"error": "Not found"}, HTTPStatus.NOT_FOUND)
            except Exception as exc:
                self._send_json({"error": str(exc)}, HTTPStatus.BAD_REQUEST)

    return AdminPortalHandler


def create_portal_server(
    host: str = "127.0.0.1",
    port: int = 8765,
    vault: AdminVault | None = None,
) -> ThreadingHTTPServer:
    v = vault or AdminVault()
    v.ensure_signing_keys(sync_android_kt=False)
    v.ensure_pin_keys(sync_android=False)
    return ThreadingHTTPServer((host, port), make_handler(v))


def main() -> None:
    parser = argparse.ArgumentParser(description="ENT Prep Local Browser Admin Portal")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8765)
    parser.add_argument("--no-browser", action="store_true")
    args = parser.parse_args()

    server = create_portal_server(host=args.host, port=args.port)
    actual_port = server.server_address[1]
    url = f"http://{args.host}:{actual_port}"
    print(f"ENT Prep Admin Portal listening on {url}", flush=True)
    if not args.no_browser:
        threading.Timer(0.5, lambda: webbrowser.open(url)).start()
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
