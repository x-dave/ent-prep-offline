"""Desktop Admin Dashboard (Tkinter) for ENT Prep Offline Activation Requests,
Payment Verification, Ed25519 Signed Licenses (File + QR Code), and Device Replacement.
"""

from __future__ import annotations

import datetime as dt
import json
import shutil
import tkinter as tk
from pathlib import Path
from tkinter import filedialog, messagebox, scrolledtext, simpledialog, ttk

from PIL import Image, ImageTk

import drm_crypto as dc
from admin_db import AdminVault


def fmt_ts(ms: int | None) -> str:
    if not ms:
        return "-"
    return dt.datetime.fromtimestamp(ms / 1000).strftime("%Y-%m-%d %H:%M")


class EntDrmAdminApp(tk.Tk):
    def __init__(self) -> None:
        super().__init__()
        self.title("ENT Prep — Offline Activation & Licensing Admin Console")
        self.geometry("1240x820")
        self.minsize(1060, 720)

        self.vault = AdminVault()
        self.key_info = self.vault.ensure_signing_keys(sync_android_kt=False)
        self.pin_key_info = self.vault.ensure_pin_keys(sync_android=False)
        self.selected_request_id: str | None = None
        self.selected_customer_id: str | None = None
        self.selected_purchase_id: str | None = None
        self.latest_artifacts = None
        self.latest_pin_result: dict | None = None
        self._qr_photo_ref: ImageTk.PhotoImage | None = None

        self._setup_styles()
        self._build_header()
        self._build_tabs()
        self.refresh_all()

    def _setup_styles(self) -> None:
        style = ttk.Style(self)
        if "clam" in style.theme_names():
            style.theme_use("clam")
        style.configure("TNotebook.Tab", padding=(14, 8), font=("Segoe UI", 10, "bold"))
        style.configure("Accent.TButton", font=("Segoe UI", 10, "bold"), padding=(12, 6))
        style.configure("Danger.TButton", font=("Segoe UI", 10, "bold"), padding=(10, 6))

    def _build_header(self) -> None:
        hdr = tk.Frame(self, bg="#0B6E5B", height=64)
        hdr.pack(fill=tk.X)
        hdr.pack_propagate(False)

        tk.Label(
            hdr,
            text="ENT Prep — Offline Activation & License Admin Dashboard",
            bg="#0B6E5B",
            fg="#FFFFFF",
            font=("Segoe UI", 15, "bold"),
        ).pack(side=tk.LEFT, padx=18)

        self.key_badge_var = tk.StringVar(
            value=f"Ed25519 Key FP: {self.key_info['fingerprint']}  |  Signing Key Admin-Only"
        )
        tk.Label(
            hdr,
            textvariable=self.key_badge_var,
            bg="#085244",
            fg="#D9FFF5",
            font=("Consolas", 9, "bold"),
            padx=10,
            pady=5,
        ).pack(side=tk.RIGHT, padx=18)

    def _build_tabs(self) -> None:
        self.nb = ttk.Notebook(self)
        self.nb.pack(fill=tk.BOTH, expand=True, padx=10, pady=10)

        self.tab_pin = ttk.Frame(self.nb)
        self.tab_requests = ttk.Frame(self.nb)
        self.tab_customers = ttk.Frame(self.nb)
        self.tab_transfer = ttk.Frame(self.nb)
        self.tab_keys = ttk.Frame(self.nb)

        self.nb.add(self.tab_pin, text="1. Quick 6-Digit Code (NayaPay)")
        self.nb.add(self.tab_requests, text="2. QR / File Requests Inbox")
        self.nb.add(self.tab_customers, text="3. Customers & Purchases")
        self.nb.add(self.tab_transfer, text="4. Device Replacement")
        self.nb.add(self.tab_keys, text="5. Keys & Vault Sync")

        self._build_pin_tab()
        self._build_requests_tab()
        self._build_customers_tab()
        self._build_transfer_tab()
        self._build_keys_tab()

    # ---------------- TAB 1: QUICK 6-DIGIT CODE ----------------
    def _build_pin_tab(self) -> None:
        top = ttk.PanedWindow(self.tab_pin, orient=tk.HORIZONTAL)
        top.pack(fill=tk.BOTH, expand=True, padx=8, pady=8)

        left = ttk.Frame(top)
        right = ttk.Frame(top)
        top.add(left, weight=4)
        top.add(right, weight=5)

        form = ttk.LabelFrame(
            left,
            text="Generate 6-Digit Offline Activation Code (NayaPay 03183515739)",
            padding=12,
        )
        form.pack(fill=tk.X, pady=(0, 8))

        ttk.Label(form, text="Student Short Code *:").grid(row=0, column=0, sticky=tk.W, pady=4)
        code_row = ttk.Frame(form)
        code_row.grid(row=0, column=1, sticky=tk.EW, padx=(8, 0), pady=4)
        self.in_pin_short = ttk.Entry(code_row, font=("Consolas", 11, "bold"))
        self.in_pin_short.pack(side=tk.LEFT, fill=tk.X, expand=True)
        self.in_pin_short.bind("<FocusOut>", lambda _e: self._try_autoparse_short_code())
        ttk.Button(code_row, text="Auto-Parse", command=self.on_parse_short_code).pack(side=tk.LEFT, padx=(6, 0))

        ttk.Label(form, text="Product Module:").grid(row=1, column=0, sticky=tk.W, pady=4)
        self.var_pin_product = tk.StringVar(value="ENT-PREP-COMPLETE")
        self.cb_pin_product = ttk.Combobox(
            form,
            textvariable=self.var_pin_product,
            values=list(dc.PRODUCT_CATALOG.keys()),
            state="readonly",
        )
        self.cb_pin_product.grid(row=1, column=1, sticky=tk.EW, padx=(8, 0), pady=4)

        ttk.Label(form, text="Activation Epoch:").grid(row=2, column=0, sticky=tk.W, pady=4)
        self.in_pin_epoch = ttk.Entry(form, width=10)
        self.in_pin_epoch.insert(0, "1")
        self.in_pin_epoch.grid(row=2, column=1, sticky=tk.W, padx=(8, 0), pady=4)

        ttk.Label(form, text="Student Name:").grid(row=3, column=0, sticky=tk.W, pady=4)
        self.in_pin_name = ttk.Entry(form)
        self.in_pin_name.grid(row=3, column=1, sticky=tk.EW, padx=(8, 0), pady=4)

        ttk.Label(form, text="WhatsApp / Contact:").grid(row=4, column=0, sticky=tk.W, pady=4)
        self.in_pin_contact = ttk.Entry(form)
        self.in_pin_contact.grid(row=4, column=1, sticky=tk.EW, padx=(8, 0), pady=4)

        ttk.Label(form, text="Amount Paid:").grid(row=5, column=0, sticky=tk.W, pady=4)
        self.in_pin_amount = ttk.Entry(form)
        self.in_pin_amount.insert(0, "2500 PKR")
        self.in_pin_amount.grid(row=5, column=1, sticky=tk.EW, padx=(8, 0), pady=4)

        ttk.Label(form, text="Payment Method:").grid(row=6, column=0, sticky=tk.W, pady=4)
        self.in_pin_method = ttk.Entry(form)
        self.in_pin_method.insert(0, "NayaPay")
        self.in_pin_method.grid(row=6, column=1, sticky=tk.EW, padx=(8, 0), pady=4)

        ttk.Label(form, text="Receipt / Txn Ref *:").grid(row=7, column=0, sticky=tk.W, pady=4)
        self.in_pin_ref = ttk.Entry(form)
        self.in_pin_ref.grid(row=7, column=1, sticky=tk.EW, padx=(8, 0), pady=4)

        form.columnconfigure(1, weight=1)
        ttk.Button(
            form,
            text="Verify Payment & Generate 6-Digit Code",
            style="Accent.TButton",
            command=self.on_generate_pin_code,
        ).grid(row=8, column=0, columnspan=2, sticky=tk.EW, pady=(12, 0))

        # Issued Code Output Card
        out_box = ttk.LabelFrame(left, text="Generated 6-Digit Code (Send to Student on WhatsApp)", padding=12)
        out_box.pack(fill=tk.BOTH, expand=True)

        self.var_big_pin = tk.StringVar(value="------")
        tk.Label(
            out_box,
            textvariable=self.var_big_pin,
            font=("Consolas", 30, "bold"),
            fg="#0B6E5B",
            bg="#ECFAF6",
            pady=10,
            relief=tk.GROOVE,
        ).pack(fill=tk.X, pady=(0, 8))

        btn_bar = ttk.Frame(out_box)
        btn_bar.pack(fill=tk.X, pady=(0, 8))
        ttk.Button(btn_bar, text="Copy 6-Digit Code", style="Accent.TButton", command=self.on_copy_only_pin).pack(side=tk.LEFT, fill=tk.X, expand=True, padx=(0, 4))
        ttk.Button(btn_bar, text="Copy WhatsApp Reply", command=self.on_copy_pin_whatsapp).pack(side=tk.LEFT, fill=tk.X, expand=True, padx=(4, 0))

        self.txt_pin_reply = scrolledtext.ScrolledText(out_box, height=5, font=("Consolas", 9))
        self.txt_pin_reply.pack(fill=tk.BOTH, expand=True)

        # Right Pane: Issued 6-Digit Codes History
        hist_box = ttk.LabelFrame(right, text="Issued 6-Digit Activation History", padding=8)
        hist_box.pack(fill=tk.BOTH, expand=True)
        pcols = ("date", "pin", "short", "product", "name", "ref")
        self.tree_pins = ttk.Treeview(hist_box, columns=pcols, show="headings", selectmode="browse")
        for col, title, w in [
            ("date", "Issued At", 115),
            ("pin", "6-Digit Code", 90),
            ("short", "Short Code", 145),
            ("product", "Product", 120),
            ("name", "Student", 115),
            ("ref", "Receipt Ref", 105),
        ]:
            self.tree_pins.heading(col, text=title)
            self.tree_pins.column(col, width=w, anchor=tk.W)
        self.tree_pins.pack(fill=tk.BOTH, expand=True)

    # ---------------- TAB 1: ACTIVATION REQUESTS INBOX ----------------
    def _build_requests_tab(self) -> None:
        import_bar = ttk.LabelFrame(
            self.tab_requests,
            text="Import Student Activation Request (JSON file or WhatsApp ENTREQ1 / ENTREQZ1 token)",
            padding=8,
        )
        import_bar.pack(fill=tk.X, padx=8, pady=(8, 4))

        self.in_req_token = ttk.Entry(import_bar)
        self.in_req_token.pack(side=tk.LEFT, fill=tk.X, expand=True, padx=(0, 8))
        ttk.Button(
            import_bar, text="Import Token", command=self.on_import_request_token
        ).pack(side=tk.LEFT, padx=(0, 6))
        ttk.Button(
            import_bar,
            text="Import Request .json File...",
            style="Accent.TButton",
            command=self.on_import_request_file,
        ).pack(side=tk.LEFT)

        paned = ttk.PanedWindow(self.tab_requests, orient=tk.HORIZONTAL)
        paned.pack(fill=tk.BOTH, expand=True, padx=8, pady=6)

        left = ttk.Frame(paned)
        right = ttk.Frame(paned)
        paned.add(left, weight=4)
        paned.add(right, weight=5)

        # Filter bar + Requests table
        filter_row = ttk.Frame(left)
        filter_row.pack(fill=tk.X, pady=(0, 4))
        ttk.Label(filter_row, text="Status Filter:").pack(side=tk.LEFT)
        self.req_status_filter = tk.StringVar(value="ALL")
        for opt in ("ALL", "PENDING", "APPROVED", "REJECTED"):
            ttk.Radiobutton(
                filter_row,
                text=opt,
                value=opt,
                variable=self.req_status_filter,
                command=self.refresh_requests,
            ).pack(side=tk.LEFT, padx=6)

        req_cols = ("req_id", "customer", "product", "device", "pay", "status")
        self.tree_reqs = ttk.Treeview(left, columns=req_cols, show="headings", selectmode="browse")
        for c, t, w in [
            ("req_id", "Request ID", 130),
            ("customer", "Customer", 115),
            ("product", "Product ID", 125),
            ("device", "Device ID", 95),
            ("pay", "Payment", 75),
            ("status", "Status", 75),
        ]:
            self.tree_reqs.heading(c, text=t)
            self.tree_reqs.column(c, width=w, anchor=tk.W)
        self.tree_reqs.pack(fill=tk.BOTH, expand=True)
        self.tree_reqs.bind("<<TreeviewSelect>>", self.on_select_request)

        # Right pane: Inspector + Payment Verification + Approve/Reject + QR/File Export
        insp = ttk.LabelFrame(right, text="Request Details, Customer & Device Info", padding=8)
        insp.pack(fill=tk.X, pady=(0, 6))
        self.txt_req_detail = scrolledtext.ScrolledText(insp, height=8, font=("Consolas", 9))
        self.txt_req_detail.pack(fill=tk.X)

        pay_box = ttk.LabelFrame(right, text="Manual Payment Verification & Approval Decision", padding=8)
        pay_box.pack(fill=tk.X, pady=(0, 6))

        ttk.Label(pay_box, text="Customer Name:").grid(row=0, column=0, sticky=tk.W, pady=2)
        self.in_rq_cust_name = ttk.Entry(pay_box, width=22)
        self.in_rq_cust_name.grid(row=0, column=1, sticky=tk.EW, padx=6, pady=2)

        ttk.Label(pay_box, text="Contact / Email:").grid(row=0, column=2, sticky=tk.W, pady=2)
        self.in_rq_cust_contact = ttk.Entry(pay_box, width=22)
        self.in_rq_cust_contact.grid(row=0, column=3, sticky=tk.EW, padx=6, pady=2)

        ttk.Label(pay_box, text="Amount Paid:").grid(row=1, column=0, sticky=tk.W, pady=2)
        self.in_rq_amount = ttk.Entry(pay_box, width=22)
        self.in_rq_amount.grid(row=1, column=1, sticky=tk.EW, padx=6, pady=2)

        ttk.Label(pay_box, text="Payment Method:").grid(row=1, column=2, sticky=tk.W, pady=2)
        self.in_rq_method = ttk.Entry(pay_box, width=22)
        self.in_rq_method.grid(row=1, column=3, sticky=tk.EW, padx=6, pady=2)

        ttk.Label(pay_box, text="Receipt / Txn Ref *:").grid(row=2, column=0, sticky=tk.W, pady=2)
        self.in_rq_ref = ttk.Entry(pay_box, width=22)
        self.in_rq_ref.grid(row=2, column=1, sticky=tk.EW, padx=6, pady=2)

        ttk.Label(pay_box, text="Replace Purchase ID (optional):").grid(row=2, column=2, sticky=tk.W, pady=2)
        self.in_rq_replace_pid = ttk.Entry(pay_box, width=22)
        self.in_rq_replace_pid.grid(row=2, column=3, sticky=tk.EW, padx=6, pady=2)

        pay_box.columnconfigure(1, weight=1)
        pay_box.columnconfigure(3, weight=1)

        act_row = ttk.Frame(pay_box)
        act_row.grid(row=3, column=0, columnspan=4, sticky=tk.EW, pady=(8, 0))
        ttk.Button(act_row, text="1. Verify Payment", command=self.on_verify_req_payment).pack(side=tk.LEFT)
        ttk.Button(
            act_row,
            text="2. Approve & Generate Signed License",
            style="Accent.TButton",
            command=self.on_approve_request,
        ).pack(side=tk.LEFT, padx=8)
        ttk.Button(
            act_row,
            text="Reject Request",
            style="Danger.TButton",
            command=self.on_reject_request,
        ).pack(side=tk.RIGHT)

        # Export & QR Preview Pane
        exp_box = ttk.LabelFrame(right, text="Signed License Export & QR Code Preview", padding=8)
        exp_box.pack(fill=tk.BOTH, expand=True)

        exp_left = ttk.Frame(exp_box)
        exp_left.pack(side=tk.LEFT, fill=tk.BOTH, expand=True)
        self.lbl_qr_preview = ttk.Label(exp_box, text="Approve a request to preview\nLicense QR Code", anchor=tk.CENTER)
        self.lbl_qr_preview.pack(side=tk.RIGHT, padx=(10, 4))

        self.txt_lic_export = scrolledtext.ScrolledText(exp_left, height=7, font=("Consolas", 8))
        self.txt_lic_export.pack(fill=tk.BOTH, expand=True)

        exp_btns = ttk.Frame(exp_left)
        exp_btns.pack(fill=tk.X, pady=(6, 0))
        ttk.Button(exp_btns, text="Save .entlic File...", command=self.on_save_license_file).pack(side=tk.LEFT)
        ttk.Button(exp_btns, text="Save QR PNG...", command=self.on_save_qr_png).pack(side=tk.LEFT, padx=4)
        ttk.Button(exp_btns, text="Copy ENTLIC1", command=self.on_copy_license_token).pack(side=tk.LEFT, padx=(0, 4))
        ttk.Button(exp_btns, text="Copy 6-Digit PIN", command=self.on_copy_artifact_pin).pack(side=tk.LEFT)

    # ---------------- TAB 2: CUSTOMERS & PURCHASES ----------------
    def _build_customers_tab(self) -> None:
        paned = ttk.PanedWindow(self.tab_customers, orient=tk.HORIZONTAL)
        paned.pack(fill=tk.BOTH, expand=True, padx=8, pady=8)

        left = ttk.Frame(paned)
        right = ttk.Frame(paned)
        paned.add(left, weight=3)
        paned.add(right, weight=4)

        form = ttk.LabelFrame(left, text="Add Student / Customer (Generates Unique AES-256 CEK)", padding=10)
        form.pack(fill=tk.X, pady=(0, 8))

        self.in_name = ttk.Entry(form)
        self.in_email = ttk.Entry(form)
        self.in_phone = ttk.Entry(form)
        for idx, (lbl, widget) in enumerate([
            ("Full Name *:", self.in_name),
            ("Email:", self.in_email),
            ("Phone / Ref:", self.in_phone),
        ]):
            ttk.Label(form, text=lbl).grid(row=idx, column=0, sticky=tk.W, pady=2)
            widget.grid(row=idx, column=1, sticky=tk.EW, padx=(8, 0), pady=2)
        form.columnconfigure(1, weight=1)
        ttk.Button(
            form, text="Create Customer + CEK", style="Accent.TButton", command=self.on_create_customer
        ).grid(row=3, column=0, columnspan=2, sticky=tk.EW, pady=(8, 0))

        list_frame = ttk.LabelFrame(left, text="Customer Records", padding=6)
        list_frame.pack(fill=tk.BOTH, expand=True)
        cols = ("id", "name", "cek", "purchases", "devices")
        self.tree_cust = ttk.Treeview(list_frame, columns=cols, show="headings", selectmode="browse")
        for col, title, w in [
            ("id", "Customer ID", 110),
            ("name", "Name", 150),
            ("cek", "CEK SHA-256", 95),
            ("purchases", "Verified", 65),
            ("devices", "Devices", 65),
        ]:
            self.tree_cust.heading(col, text=title)
            self.tree_cust.column(col, width=w, anchor=tk.W)
        self.tree_cust.pack(fill=tk.BOTH, expand=True)
        self.tree_cust.bind("<<TreeviewSelect>>", self.on_select_customer)

        pur_form = ttk.LabelFrame(right, text="Record One-Time Lifetime Purchase", padding=10)
        pur_form.pack(fill=tk.X, pady=(0, 8))

        self.lbl_sel_cust = ttk.Label(pur_form, text="Select a customer on the left first.", font=("Segoe UI", 9, "bold"))
        self.lbl_sel_cust.grid(row=0, column=0, columnspan=4, sticky=tk.W, pady=(0, 6))

        ttk.Label(pur_form, text="Amount:").grid(row=1, column=0, sticky=tk.W)
        self.in_amount = ttk.Entry(pur_form, width=14)
        self.in_amount.insert(0, "2500 PKR")
        self.in_amount.grid(row=1, column=1, sticky=tk.EW, padx=6)

        ttk.Label(pur_form, text="Payment Ref:").grid(row=1, column=2, sticky=tk.W)
        self.in_pay_ref = ttk.Entry(pur_form, width=18)
        self.in_pay_ref.grid(row=1, column=3, sticky=tk.EW, padx=(6, 0))

        self.var_sub_ear = tk.BooleanVar(value=True)
        self.var_sub_nose = tk.BooleanVar(value=True)
        self.var_sub_throat = tk.BooleanVar(value=True)
        self.var_auto_verify = tk.BooleanVar(value=True)

        chk_row = ttk.Frame(pur_form)
        chk_row.grid(row=2, column=0, columnspan=4, sticky=tk.W, pady=6)
        ttk.Checkbutton(chk_row, text="Ear (437)", variable=self.var_sub_ear).pack(side=tk.LEFT, padx=(0, 10))
        ttk.Checkbutton(chk_row, text="Nose (382)", variable=self.var_sub_nose).pack(side=tk.LEFT, padx=(0, 10))
        ttk.Checkbutton(chk_row, text="Throat (615)", variable=self.var_sub_throat).pack(side=tk.LEFT, padx=(0, 14))
        ttk.Checkbutton(chk_row, text="Payment Verified", variable=self.var_auto_verify).pack(side=tk.LEFT)

        ttk.Button(
            pur_form, text="Add Lifetime Purchase", style="Accent.TButton", command=self.on_add_purchase
        ).grid(row=3, column=0, columnspan=4, sticky=tk.EW)
        pur_form.columnconfigure(1, weight=1)
        pur_form.columnconfigure(3, weight=1)

        det_frame = ttk.LabelFrame(right, text="Purchases, Bound Devices & Activation History", padding=6)
        det_frame.pack(fill=tk.BOTH, expand=True)
        self.tree_pur = ttk.Treeview(
            det_frame,
            columns=("pid", "subjects", "amount", "ref", "verified", "pack"),
            show="headings",
            selectmode="browse",
            height=5,
        )
        for c, t, w in [
            ("pid", "Purchase ID", 105),
            ("subjects", "Subjects", 130),
            ("amount", "Amount", 85),
            ("ref", "Payment Ref", 110),
            ("verified", "Verified", 70),
            ("pack", "Content Pack", 140),
        ]:
            self.tree_pur.heading(c, text=t)
            self.tree_pur.column(c, width=w)
        self.tree_pur.pack(fill=tk.BOTH, expand=True)
        self.tree_pur.bind("<<TreeviewSelect>>", self.on_select_purchase)

        btn_row = ttk.Frame(det_frame)
        btn_row.pack(fill=tk.X, pady=(6, 0))
        ttk.Button(btn_row, text="Verify Selected Payment", command=self.on_verify_purchase).pack(side=tk.LEFT)

        self.txt_cust_devices = scrolledtext.ScrolledText(right, height=8, font=("Consolas", 9))
        self.txt_cust_devices.pack(fill=tk.X, pady=(8, 0))

    # ---------------- TAB 3: DEVICE REPLACEMENT ----------------
    def _build_transfer_tab(self) -> None:
        box = ttk.LabelFrame(
            self.tab_transfer,
            text="Replace / Transfer Student Device (Revokes Previous Device, Increments Epoch & Reissues License)",
            padding=10,
        )
        box.pack(fill=tk.X, padx=10, pady=8)

        self.lbl_rep_target = ttk.Label(box, text="Selected Purchase: None (select in Tab 2)", font=("Segoe UI", 10, "bold"))
        self.lbl_rep_target.pack(anchor=tk.W, pady=(0, 6))

        meta_row = ttk.Frame(box)
        meta_row.pack(fill=tk.X, pady=(0, 6))
        ttk.Label(meta_row, text="Replacement Reason:").pack(side=tk.LEFT)
        self.in_rep_reason = ttk.Entry(meta_row, width=40)
        self.in_rep_reason.insert(0, "Phone upgraded / damaged")
        self.in_rep_reason.pack(side=tk.LEFT, padx=8)

        self.var_rotate_cek = tk.BooleanVar(value=False)
        ttk.Checkbutton(
            meta_row,
            text="Rotate Customer CEK & re-encrypt .entpack (recommended if old phone lost/stolen)",
            variable=self.var_rotate_cek,
        ).pack(side=tk.LEFT, padx=8)

        ttk.Label(box, text="New Device Activation Request (.json, .entreq, ENTREQ1, or ENTREQZ1):").pack(anchor=tk.W)
        self.txt_rep_req = scrolledtext.ScrolledText(box, height=5, font=("Consolas", 9))
        self.txt_rep_req.pack(fill=tk.X, pady=(2, 6))

        btn_row = ttk.Frame(box)
        btn_row.pack(fill=tk.X)
        ttk.Button(btn_row, text="Load New Device Request...", command=lambda: self._load_file_into(self.txt_rep_req)).pack(side=tk.LEFT)
        ttk.Button(
            btn_row,
            text="Revoke Old Device & Reissue Signed License",
            style="Accent.TButton",
            command=self.on_replace_device,
        ).pack(side=tk.RIGHT)

        out = ttk.LabelFrame(self.tab_transfer, text="Replacement Result & Export Paths", padding=10)
        out.pack(fill=tk.BOTH, expand=True, padx=10, pady=(0, 10))
        self.txt_rep_output = scrolledtext.ScrolledText(out, font=("Consolas", 9))
        self.txt_rep_output.pack(fill=tk.BOTH, expand=True)

    # ---------------- TAB 4: KEYS & AUDIT ----------------
    def _build_keys_tab(self) -> None:
        key_box = ttk.LabelFrame(self.tab_keys, text="Ed25519 Signing Key Management (Private Key Admin-Only)", padding=10)
        key_box.pack(fill=tk.X, padx=10, pady=8)

        self.txt_key_info = scrolledtext.ScrolledText(key_box, height=6, font=("Consolas", 9))
        self.txt_key_info.pack(fill=tk.X)

        kbtns = ttk.Frame(key_box)
        kbtns.pack(fill=tk.X, pady=(6, 0))
        ttk.Button(
            kbtns,
            text="Sync ONLY Public Verification Key to Android APK",
            style="Accent.TButton",
            command=self.on_sync_android_pubkey,
        ).pack(side=tk.LEFT)
        ttk.Button(
            kbtns,
            text="Rebuild & Sync 6-Digit APK Vault",
            command=self.on_sync_pin_vault,
        ).pack(side=tk.LEFT, padx=8)
        ttk.Button(kbtns, text="Refresh Audit Log", command=self.refresh_audit_log).pack(side=tk.RIGHT)

        log_box = ttk.LabelFrame(self.tab_keys, text="Activation History & Security Audit Log", padding=8)
        log_box.pack(fill=tk.BOTH, expand=True, padx=10, pady=(0, 10))
        self.txt_audit = scrolledtext.ScrolledText(log_box, font=("Consolas", 9))
        self.txt_audit.pack(fill=tk.BOTH, expand=True)

    # ---------------- HANDLERS ----------------
    def refresh_all(self) -> None:
        self.refresh_pins()
        self.refresh_requests()
        self.refresh_customers()
        self.refresh_key_info()
        self.refresh_audit_log()

    def refresh_pins(self) -> None:
        for item in self.tree_pins.get_children():
            self.tree_pins.delete(item)
        for p in self.vault.list_pin_activations():
            self.tree_pins.insert(
                "",
                tk.END,
                values=(
                    fmt_ts(p["created_at_ms"]),
                    p["pin_code"],
                    p["short_code"],
                    p["product_id"],
                    p["customer_name"],
                    p["payment_reference"],
                ),
            )

    def _try_autoparse_short_code(self) -> None:
        raw = self.in_pin_short.get().strip()
        if not raw:
            return
        try:
            parsed = dc.parse_short_request_code(
                raw,
                default_product_id=self.var_pin_product.get(),
                default_epoch=int(self.in_pin_epoch.get() or "1"),
            )
            self.var_pin_product.set(parsed["product_id"])
            self.in_pin_epoch.delete(0, tk.END)
            self.in_pin_epoch.insert(0, str(parsed["epoch"]))
        except Exception:
            pass

    def on_parse_short_code(self) -> None:
        raw = self.in_pin_short.get().strip()
        if not raw:
            messagebox.showwarning("Missing Code", "Paste the student's Short Code (e.g. ENT-4F9A-1C20-C1-B7).")
            return
        try:
            parsed = dc.parse_short_request_code(
                raw,
                default_product_id=self.var_pin_product.get(),
                default_epoch=int(self.in_pin_epoch.get() or "1"),
            )
            self.in_pin_short.delete(0, tk.END)
            self.in_pin_short.insert(0, parsed["short_code"])
            self.var_pin_product.set(parsed["product_id"])
            self.in_pin_epoch.delete(0, tk.END)
            self.in_pin_epoch.insert(0, str(parsed["epoch"]))
            prod_meta = dc.PRODUCT_CATALOG.get(parsed["product_id"])
            if prod_meta and self.in_pin_amount.get().strip() in ("", "2500 PKR", "1000 PKR"):
                self.in_pin_amount.delete(0, tk.END)
                self.in_pin_amount.insert(0, prod_meta["default_amount"])
        except Exception as exc:
            messagebox.showerror("Invalid Short Code", str(exc))

    def on_generate_pin_code(self) -> None:
        try:
            raw = self.in_pin_short.get().strip()
            parsed = dc.parse_short_request_code(
                raw,
                default_product_id=self.var_pin_product.get(),
                default_epoch=int(self.in_pin_epoch.get() or "1"),
            )
            # If the student pasted a full tagged code (ENT-XXXX-XXXX-E1-XX), sync dropdown/epoch to it cleanly
            if raw.upper().startswith("ENT-"):
                self.var_pin_product.set(parsed["product_id"])
                self.in_pin_epoch.delete(0, tk.END)
                self.in_pin_epoch.insert(0, str(parsed["epoch"]))
            res = self.vault.issue_pin_activation(
                parsed["short_code"],
                payment_reference=self.in_pin_ref.get(),
                customer_name=self.in_pin_name.get(),
                customer_contact=self.in_pin_contact.get(),
                amount_paid=self.in_pin_amount.get(),
                payment_method=self.in_pin_method.get(),
                product_id=self.var_pin_product.get(),
                epoch=int(self.in_pin_epoch.get() or "1"),
            )
            self.latest_pin_result = res
            self.var_big_pin.set(res["pin_code"])
            self.txt_pin_reply.delete("1.0", tk.END)
            self.txt_pin_reply.insert(tk.END, res["whatsapp_reply"])
            self.refresh_all()
            messagebox.showinfo(
                "6-Digit Code Ready",
                f"Generated 6-digit code: {res['pin_code']}\nDevice Code: {res['short_code']}",
            )
        except Exception as exc:
            messagebox.showerror("Generate 6-Digit Code Failed", str(exc))

    def on_copy_only_pin(self) -> None:
        if not self.latest_pin_result:
            messagebox.showwarning("No Code", "Generate a 6-digit code first.")
            return
        self.clipboard_clear()
        self.clipboard_append(self.latest_pin_result["pin_code"])
        messagebox.showinfo("Copied", f"Copied 6-digit code {self.latest_pin_result['pin_code']}.")

    def on_copy_pin_whatsapp(self) -> None:
        if not self.latest_pin_result:
            messagebox.showwarning("No Code", "Generate a 6-digit code first.")
            return
        self.clipboard_clear()
        self.clipboard_append(self.latest_pin_result["whatsapp_reply"])
        messagebox.showinfo("Copied", "Copied WhatsApp reply message to clipboard.")

    def refresh_requests(self) -> None:
        for item in self.tree_reqs.get_children():
            self.tree_reqs.delete(item)
        flt = self.req_status_filter.get()
        for r in self.vault.list_activation_requests(flt):
            self.tree_reqs.insert(
                "",
                tk.END,
                iid=r["request_id"],
                values=(
                    r["request_id"],
                    r["customer_name"],
                    r["product_id"],
                    r["device_id"][:10] + "...",
                    "VERIFIED" if r["payment_verified"] else "UNVERIFIED",
                    r["status"],
                ),
            )

    def on_import_request_token(self) -> None:
        raw = self.in_req_token.get().strip()
        if not raw:
            messagebox.showwarning("Missing Request", "Paste an ENTREQ1 / ENTREQZ1 token or JSON string.")
            return
        try:
            row = self.vault.import_activation_request(raw)
            self.in_req_token.delete(0, tk.END)
            self.refresh_all()
            self.tree_reqs.selection_set(row["request_id"])
            self.on_select_request()
        except Exception as exc:
            messagebox.showerror("Invalid Request", str(exc))

    def on_import_request_file(self) -> None:
        path = filedialog.askopenfilename(
            title="Select Student Activation Request (.json / .entreq)",
            filetypes=[("Activation Request JSON", "*.json *.entreq *.txt"), ("All Files", "*.*")],
        )
        if not path:
            return
        try:
            row = self.vault.import_activation_request(Path(path).read_text(encoding="utf-8"))
            self.refresh_all()
            self.tree_reqs.selection_set(row["request_id"])
            self.on_select_request()
        except Exception as exc:
            messagebox.showerror("Import Request Failed", str(exc))

    def on_select_request(self, _evt=None) -> None:
        sel = self.tree_reqs.selection()
        if not sel:
            return
        rid = sel[0]
        self.selected_request_id = rid
        matches = [r for r in self.vault.list_activation_requests("ALL") if r["request_id"] == rid]
        if not matches:
            return
        r = matches[0]
        self.txt_req_detail.delete("1.0", tk.END)
        self.txt_req_detail.insert(
            tk.END,
            f"Request ID        : {r['request_id']}   [ECDSA Keystore Signature VERIFIED]\n"
            f"Status            : {r['status']}  "
            + (f"(Reason: {r['rejection_reason']})" if r["status"] == "REJECTED" else "")
            + "\n"
            f"Product ID        : {r['product_id']}  |  Content Pack: {r['content_package_id']}\n"
            f"App Version       : {r['app_version']}  |  Replacement Flag: {bool(r['is_replacement'])}\n"
            f"Device ID         : {r['device_id']}  ({r['device_label']})\n"
            f"Customer (Linked) : {r['customer_id'] or '(Will auto-create on approve)'}\n"
            f"Submitted At      : {fmt_ts(r['created_at_ms'])}\n"
            f"Issued License ID : {r['license_id'] or '-'}\n",
        )
        self.in_rq_cust_name.delete(0, tk.END)
        self.in_rq_cust_name.insert(0, r["customer_name"])
        self.in_rq_cust_contact.delete(0, tk.END)
        self.in_rq_cust_contact.insert(0, r["customer_contact"])
        self.in_rq_amount.delete(0, tk.END)
        self.in_rq_amount.insert(0, r["amount_paid"])
        self.in_rq_method.delete(0, tk.END)
        self.in_rq_method.insert(0, r["payment_method"])
        self.in_rq_ref.delete(0, tk.END)
        self.in_rq_ref.insert(0, r["payment_reference"])

    def on_verify_req_payment(self) -> None:
        if not self.selected_request_id:
            messagebox.showwarning("No Request", "Select an activation request first.")
            return
        try:
            self.vault.verify_request_payment(
                self.selected_request_id,
                amount_paid=self.in_rq_amount.get(),
                payment_method=self.in_rq_method.get(),
                payment_reference=self.in_rq_ref.get(),
                customer_name=self.in_rq_cust_name.get(),
                customer_contact=self.in_rq_cust_contact.get(),
            )
            self.refresh_all()
            self.tree_reqs.selection_set(self.selected_request_id)
            self.on_select_request()
            messagebox.showinfo("Payment Verified", "Payment marked VERIFIED. Ready to approve.")
        except Exception as exc:
            messagebox.showerror("Payment Verification Error", str(exc))

    def on_approve_request(self) -> None:
        if not self.selected_request_id:
            messagebox.showwarning("No Request", "Select an activation request first.")
            return
        try:
            rep_pid = self.in_rq_replace_pid.get().strip() or None
            res = self.vault.approve_activation_request(
                self.selected_request_id,
                replace_existing_purchase_id=rep_pid,
            )
            self.latest_artifacts = res
            self._show_export_artifacts(res)
            self.refresh_all()
            self.tree_reqs.selection_set(self.selected_request_id)
            self.on_select_request()
            messagebox.showinfo(
                "Approved & Signed",
                f"Approved {self.selected_request_id}!\nIssued Ed25519 License: {res.license_id}\n\n"
                f"Files saved in:\n{res.license_path.parent}",
            )
        except Exception as exc:
            messagebox.showerror("Approval Error", str(exc))

    def on_reject_request(self) -> None:
        if not self.selected_request_id:
            messagebox.showwarning("No Request", "Select an activation request first.")
            return
        reason = simpledialog.askstring(
            "Reject Activation Request",
            f"Enter rejection reason for {self.selected_request_id}:",
            initialvalue="Payment reference unverified",
        )
        if reason is None:
            return
        try:
            self.vault.reject_activation_request(self.selected_request_id, reason)
            self.refresh_all()
            self.tree_reqs.selection_set(self.selected_request_id)
            self.on_select_request()
        except Exception as exc:
            messagebox.showerror("Reject Error", str(exc))

    def _show_export_artifacts(self, res) -> None:
        self.txt_lic_export.delete("1.0", tk.END)
        self.txt_lic_export.insert(
            tk.END,
            f"6-Digit Code     : {res.pin_code}  (Short Code: {res.short_code})\n"
            f"License ID       : {res.license_id} (Epoch {res.license_epoch})\n"
            f"Device ID        : {res.device_id}\n"
            f"License File     : {res.license_path}\n"
            f"License QR PNG   : {res.qr_path}\n"
            f"1-File .entbundle: {res.bundle_path}\n\n"
            f"ENTLIC1 Token:\n{res.compact_token}\n",
        )
        pil_img = Image.open(res.qr_path).resize((210, 210), Image.Resampling.NEAREST)
        self._qr_photo_ref = ImageTk.PhotoImage(pil_img)
        self.lbl_qr_preview.config(image=self._qr_photo_ref, text="")

    def on_save_license_file(self) -> None:
        if not self.latest_artifacts:
            messagebox.showwarning("No License", "Approve a request first.")
            return
        dst = filedialog.asksaveasfilename(
            title="Save Signed License File",
            initialfile=self.latest_artifacts.license_path.name,
            defaultextension=".entlic",
            filetypes=[("ENT License File", "*.entlic *.json"), ("All Files", "*.*")],
        )
        if dst:
            shutil.copy2(self.latest_artifacts.license_path, dst)

    def on_save_qr_png(self) -> None:
        if not self.latest_artifacts:
            messagebox.showwarning("No License QR", "Approve a request first.")
            return
        dst = filedialog.asksaveasfilename(
            title="Save License QR Code PNG",
            initialfile=self.latest_artifacts.qr_path.name,
            defaultextension=".png",
            filetypes=[("PNG Image", "*.png")],
        )
        if dst:
            shutil.copy2(self.latest_artifacts.qr_path, dst)

    def on_copy_license_token(self) -> None:
        if not self.latest_artifacts:
            messagebox.showwarning("No License", "Approve a request first.")
            return
        self.clipboard_clear()
        self.clipboard_append(self.latest_artifacts.compact_token)
        messagebox.showinfo("Copied", "Copied ENTLIC1 signed license token to clipboard.")

    def on_copy_artifact_pin(self) -> None:
        if not self.latest_artifacts or not self.latest_artifacts.pin_code:
            messagebox.showwarning("No Code", "Approve a request first.")
            return
        self.clipboard_clear()
        self.clipboard_append(self.latest_artifacts.pin_code)
        messagebox.showinfo(
            "Copied",
            f"Copied 6-digit code {self.latest_artifacts.pin_code} (for {self.latest_artifacts.short_code}).",
        )

    # ---------------- TAB 2-4 HELPERS ----------------
    def refresh_customers(self) -> None:
        for item in self.tree_cust.get_children():
            self.tree_cust.delete(item)
        for row in self.vault.list_customers_summary():
            self.tree_cust.insert(
                "",
                tk.END,
                iid=row["customer_id"],
                values=(
                    row["customer_id"],
                    row["full_name"],
                    row["cek_sha256_prefix"],
                    f"{row['verified_purchases']}/{row['purchase_count']}",
                    row["active_devices"],
                ),
            )

    def refresh_key_info(self) -> None:
        info = self.vault.ensure_signing_keys(sync_android_kt=False)
        pinfo = self.vault.ensure_pin_keys(sync_android=False)
        self.key_info = info
        self.pin_key_info = pinfo
        self.key_badge_var.set(f"Ed25519 FP: {info['fingerprint']}  |  6-Digit PIN FP: {pinfo['fingerprint']}")
        self.txt_key_info.delete("1.0", tk.END)
        self.txt_key_info.insert(
            tk.END,
            f"Public Key Raw Base64     : {info['public_key_b64']}\n"
            f"Ed25519 Key SHA-256 FP    : {info['fingerprint']}\n"
            f"Private Key (Admin Only)  : {info['private_key_path']}\n"
            f"6-Digit PIN Config FP     : {pinfo['fingerprint']}  (Vault: {dc.ANDROID_BUNDLED_VAULT_ASSET})\n"
            f"Android Public Key Target : {dc.KOTLIN_PUBKEY_CONFIG}\n"
            f"Exports Folder            : {self.vault.exports_dir}\n",
        )

    def refresh_audit_log(self) -> None:
        self.txt_audit.delete("1.0", tk.END)
        for ev in self.vault.list_audit_log(140):
            self.txt_audit.insert(
                tk.END,
                f"[{fmt_ts(ev['created_at_ms'])}] {ev['action']:24s} | {ev['customer_id']:14s} | {ev['details']}\n",
            )

    def on_select_customer(self, _evt=None) -> None:
        sel = self.tree_cust.selection()
        if not sel:
            return
        cid = sel[0]
        self.selected_customer_id = cid
        detail = self.vault.get_customer_details(cid)
        c = detail["customer"]
        self.lbl_sel_cust.config(text=f"Customer: {c['full_name']} ({c['customer_id']}) • CEK: {c['cek_sha256_prefix']}")

        for item in self.tree_pur.get_children():
            self.tree_pur.delete(item)
        for p in detail["purchases"]:
            subjs = ", ".join(json.loads(p["purchased_subjects_json"]))
            self.tree_pur.insert(
                "",
                tk.END,
                iid=p["purchase_id"],
                values=(
                    p["purchase_id"],
                    subjs,
                    p["amount_paid"],
                    p["payment_reference"],
                    "YES" if p["payment_verified"] else "PENDING",
                    p["content_pack_id"],
                ),
            )

        self.txt_cust_devices.delete("1.0", tk.END)
        self.txt_cust_devices.insert(tk.END, "=== BOUND & REPLACED DEVICES ===\n")
        for d in detail["devices"]:
            self.txt_cust_devices.insert(
                tk.END,
                f"- {d['device_id']} ({d['device_label']}) | status={d['status']} | auth={fmt_ts(d['authorized_at_ms'])}"
                + (f" | replaced_by={d['replaced_by_device_id']} reason={d['revoke_reason']}" if d["status"] != "AUTHORIZED" else "")
                + "\n",
            )
        self.txt_cust_devices.insert(tk.END, "\n=== ISSUED LICENSES ===\n")
        for lic in detail["licenses"]:
            self.txt_cust_devices.insert(
                tk.END,
                f"- {lic['license_id']} | epoch={lic['license_epoch']} | device={lic['device_id']} | status={lic['status']}\n",
            )
        if detail["purchases"]:
            first_pid = detail["purchases"][0]["purchase_id"]
            self.tree_pur.selection_set(first_pid)
            self.on_select_purchase()

    def on_select_purchase(self, _evt=None) -> None:
        sel = self.tree_pur.selection()
        if not sel:
            return
        self.selected_purchase_id = sel[0]
        self.lbl_rep_target.config(text=f"Selected Purchase: {self.selected_purchase_id} (Customer {self.selected_customer_id})")

    def on_create_customer(self) -> None:
        try:
            cid = self.vault.create_customer(self.in_name.get(), self.in_email.get(), self.in_phone.get())
            self.in_name.delete(0, tk.END)
            self.in_email.delete(0, tk.END)
            self.in_phone.delete(0, tk.END)
            self.refresh_all()
            self.tree_cust.selection_set(cid)
            self.on_select_customer()
        except Exception as exc:
            messagebox.showerror("Error", str(exc))

    def on_add_purchase(self) -> None:
        if not self.selected_customer_id:
            messagebox.showwarning("No Customer", "Select a customer first.")
            return
        subjects = [s for s, v in [("Ear", self.var_sub_ear), ("Nose", self.var_sub_nose), ("Throat", self.var_sub_throat)] if v.get()]
        if not subjects:
            messagebox.showwarning("Subjects Required", "Select at least one subject.")
            return
        try:
            pid = self.vault.create_purchase(
                self.selected_customer_id,
                amount_paid=self.in_amount.get(),
                payment_reference=self.in_pay_ref.get(),
                purchased_subjects=subjects,
                verified=self.var_auto_verify.get(),
            )
            self.selected_purchase_id = pid
            self.refresh_all()
            self.tree_cust.selection_set(self.selected_customer_id)
            self.on_select_customer()
        except Exception as exc:
            messagebox.showerror("Error", str(exc))

    def on_verify_purchase(self) -> None:
        if not self.selected_purchase_id:
            messagebox.showwarning("No Purchase", "Select a purchase row first.")
            return
        try:
            self.vault.verify_payment(self.selected_purchase_id, self.in_pay_ref.get() or None)
            self.refresh_all()
            if self.selected_customer_id:
                self.tree_cust.selection_set(self.selected_customer_id)
                self.on_select_customer()
        except Exception as exc:
            messagebox.showerror("Error", str(exc))

    def _load_file_into(self, text_widget: scrolledtext.ScrolledText) -> None:
        path = filedialog.askopenfilename(
            title="Select Device Activation Request (.json / .entreq / .txt)",
            filetypes=[("Activation Request", "*.json *.entreq *.txt"), ("All Files", "*.*")],
        )
        if path:
            text_widget.delete("1.0", tk.END)
            text_widget.insert(tk.END, Path(path).read_text(encoding="utf-8"))

    def on_replace_device(self) -> None:
        if not self.selected_purchase_id:
            messagebox.showwarning("No Purchase Selected", "Select a customer & purchase in Tab 2.")
            return
        try:
            raw = self.txt_rep_req.get("1.0", tk.END)
            res = self.vault.replace_device_and_reissue(
                self.selected_purchase_id,
                raw,
                reason=self.in_rep_reason.get(),
                rotate_cek=self.var_rotate_cek.get(),
            )
            self.latest_artifacts = res
            self._show_export_artifacts(res)
            self.txt_rep_output.delete("1.0", tk.END)
            self.txt_rep_output.insert(
                tk.END,
                f"Replaced device -> {res.license_id} (Epoch {res.license_epoch})\n"
                f"6-Digit PIN   : {res.pin_code} (Short Code: {res.short_code})\n"
                f"License File  : {res.license_path}\n"
                f"QR Code PNG   : {res.qr_path}\n"
                f"1-File Bundle : {res.bundle_path}\n",
            )
            self.refresh_all()
            messagebox.showinfo("Device Replaced", f"Reissued {res.license_id} (Epoch {res.license_epoch})")
        except Exception as exc:
            messagebox.showerror("Device Transfer Error", str(exc))

    def on_sync_android_pubkey(self) -> None:
        try:
            info = self.vault.ensure_signing_keys(sync_android_kt=True)
            self.refresh_all()
            messagebox.showinfo("Synced Public Key", f"Synced Ed25519 public key ({info['fingerprint']}) to APK.")
        except Exception as exc:
            messagebox.showerror("Sync Error", str(exc))

    def on_sync_pin_vault(self) -> None:
        try:
            info = self.vault.ensure_pin_keys(sync_android=True)
            self.refresh_all()
            messagebox.showinfo(
                "Bundled APK Vault Built",
                f"Built encrypted bundled_vault.bin ({info.get('asset_count', 0)} assets) & synced PinVaultConfig.kt (FP: {info['fingerprint']}).\nRebuild the Android APK to ship this vault.",
            )
        except Exception as exc:
            messagebox.showerror("Vault Sync Error", str(exc))


if __name__ == "__main__":
    app = EntDrmAdminApp()
    app.mainloop()
