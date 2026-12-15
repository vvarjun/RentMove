"""Generate a plain-English 11-month residential rent agreement as a PDF: a review draft, or a copy
laid out to print on non-judicial stamp paper (see build_agreement_pdf).

This produces a DRAFT for the parties to review. It is not legal advice, is not on stamp paper and
is not a legal instrument until the parties execute it properly. Clauses marked "default" are
RentMove's standard starting terms; the parties may amend them. Personal addresses and ID numbers
are NOT stored by RentMove, so the document leaves fill-in lines for them.

Text is limited to Latin-1 (Helvetica/Times built-in fonts). Input that cannot be rendered is
refused rather than silently altered, matching the Spring API's draft-summary behaviour.
"""
from __future__ import annotations

import datetime as dt
import io
import calendar
from dataclasses import dataclass
from decimal import Decimal
from xml.sax.saxutils import escape

from reportlab.lib import colors
from reportlab.lib.enums import TA_CENTER, TA_JUSTIFY
from reportlab.lib.pagesizes import A4, LEGAL
from reportlab.lib.styles import ParagraphStyle
from reportlab.lib.units import mm
from reportlab.pdfgen import canvas
from reportlab.platypus import (BaseDocTemplate, Frame, KeepTogether, PageTemplate, Paragraph, SimpleDocTemplate,
                                Spacer, Table, TableStyle)

MAX_TEXT = 2000
DEFAULT_NOTICE_DAYS = 30
DEFAULT_DEPOSIT_REFUND_DAYS = 30
# Stamp duty RentMove states for an 11-month Kerala rent agreement. Other states have their own rates,
# so for them the draft names no figure. Confirm the current amount and any registration requirement.
STAMP_DUTY_INR = Decimal("500")

# Stamp-paper layout. Indian non-judicial stamp paper carries the printed stamp across the top of the
# first sheet, so page 1 starts lower; later pages are plain sheets of the same size. Sizes are what
# vendors commonly sell; measure the actual sheet and adjust the top space if the stamp is larger.
PAPER_SIZES = {"A4": A4, "LEGAL": LEGAL}
DEFAULT_STAMP_SPACE_MM = {"A4": 120, "LEGAL": 140}
STAMP_SPACE_RANGE_MM = (60, 200)
LAYOUTS = ("draft", "stamp_paper")


class AgreementError(ValueError):
    """The agreement data cannot be turned into a valid 11-month draft."""


@dataclass
class AgreementData:
    agreement_id: int
    status: str
    term_type: str
    owner_name: str
    tenant_name: str
    property_title: str
    property_type: str
    locality: str | None
    city: str
    state: str
    area_sqft: Decimal | None
    start_date: dt.date
    end_date: dt.date | None
    rent_amount: Decimal
    deposit_amount: Decimal
    billing_day: int
    owner_conditions: str | None = None
    tenant_requests: str | None = None
    generated_on: dt.date | None = None
    late_fee_type: str = "NONE"           # NONE, FLAT or PERCENT
    late_fee_value: Decimal = Decimal("0")
    late_fee_grace_days: int = 5
    notice_days: int = DEFAULT_NOTICE_DAYS


# ---------- helpers ----------
def max_end_date(start: dt.date) -> dt.date:
    """Latest permitted end date: 11 months on, less one day (Java's start.plusMonths(11).minusDays(1)).

    Mirrors the API and the Angular rule (elevenMonthEnd). The term must stay under one year: from
    1 April 2024 Kerala charges the flat Rs. 500 only on leases "for a term less than one year".
    """
    month0 = start.month - 1 + 11
    year, month = start.year + month0 // 12, month0 % 12 + 1
    day = min(start.day, calendar.monthrange(year, month)[1])
    return dt.date(year, month, day) - dt.timedelta(days=1)


_ONES = ["", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten", "Eleven", "Twelve",
         "Thirteen", "Fourteen", "Fifteen", "Sixteen", "Seventeen", "Eighteen", "Nineteen"]
_TENS = ["", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety"]


def _below_thousand(n: int) -> str:
    parts = []
    if n >= 100:
        parts.append(_ONES[n // 100] + " Hundred")
        n %= 100
    if n >= 20:
        parts.append(_TENS[n // 10] + (("-" + _ONES[n % 10]) if n % 10 else ""))
    elif n:
        parts.append(_ONES[n])
    return " ".join(parts)


def number_to_words_indian(n: int) -> str:
    """Whole rupees in the Indian numbering system (thousand, lakh, crore)."""
    if n < 0:
        raise ValueError("negative amount")
    if n == 0:
        return "Zero"
    out = []
    for unit, size in (("Crore", 10_000_000), ("Lakh", 100_000), ("Thousand", 1_000)):
        if n >= size:
            out.append(_below_thousand(n // size) + " " + unit)
            n %= size
    if n:
        out.append(_below_thousand(n))
    return " ".join(out)


def _group_indian(n: int) -> str:
    s = str(n)
    if len(s) <= 3:
        return s
    head, tail = s[:-3], s[-3:]
    groups = []
    while len(head) > 2:
        groups.insert(0, head[-2:])
        head = head[:-2]
    if head:
        groups.insert(0, head)
    return ",".join(groups + [tail])


def inr(amount: Decimal) -> str:
    """'Rs. 1,25,000/-' (paise shown only when present)."""
    amount = Decimal(amount).quantize(Decimal("0.01"))
    rupees, paise = int(amount), int((amount - int(amount)) * 100)
    base = f"Rs. {_group_indian(rupees)}"
    return base + (f".{paise:02d}" if paise else "/-")


def inr_words(amount: Decimal) -> str:
    amount = Decimal(amount).quantize(Decimal("0.01"))
    rupees, paise = int(amount), int((amount - int(amount)) * 100)
    words = f"Rupees {number_to_words_indian(rupees)}"
    if paise:
        words += f" and {number_to_words_indian(paise)} Paise"
    return words + " only"


def fmt_date(d: dt.date) -> str:
    return f"{d.day} {d.strftime('%B %Y')}"


def _clean(text: str | None, label: str) -> str:
    """Latin-1 only and length-limited; returned XML-escaped for ReportLab paragraphs."""
    value = (text or "").strip()
    if len(value) > MAX_TEXT:
        raise AgreementError(f"{label} is longer than {MAX_TEXT} characters")
    try:
        value.encode("latin-1")
    except UnicodeEncodeError:
        raise AgreementError(f"{label} contains characters this draft cannot render (Latin-1 text only)")
    return escape(value).replace("\n", "<br/>")


def validate(d: AgreementData) -> None:
    if d.term_type != "LONG_TERM":
        raise AgreementError("rent agreements are for long-term tenancies; short stays use booking terms")
    if d.end_date is None:
        raise AgreementError("an 11-month agreement needs an end date")
    if d.end_date <= d.start_date:
        raise AgreementError("end date must be after the start date")
    if d.end_date > max_end_date(d.start_date):
        raise AgreementError("term is longer than 11 months; use a shorter term or a registered lease")
    if d.rent_amount <= 0:
        raise AgreementError("monthly rent must be positive")
    if not 1 <= d.billing_day <= 28:
        raise AgreementError("billing day must be between 1 and 28")


# ---------- document ----------
def _styles():
    base = ParagraphStyle("base", fontName="Times-Roman", fontSize=10.5, leading=14.5, alignment=TA_JUSTIFY, spaceAfter=5)
    return {
        "title": ParagraphStyle("title", parent=base, fontName="Times-Bold", fontSize=15, leading=19,
                                alignment=TA_CENTER, spaceAfter=2),
        "sub": ParagraphStyle("sub", parent=base, alignment=TA_CENTER, fontSize=9.5, textColor=colors.HexColor("#444444")),
        "notice": ParagraphStyle("notice", parent=base, fontSize=9, leading=12, textColor=colors.HexColor("#7a1f1f"),
                                 borderColor=colors.HexColor("#c9a0a0"), borderWidth=0.6, borderPadding=5, spaceAfter=10),
        "h": ParagraphStyle("h", parent=base, fontName="Times-Bold", spaceBefore=6, spaceAfter=3, alignment=0, keepWithNext=1),
        "body": base,
        "small": ParagraphStyle("small", parent=base, fontSize=9, leading=12),
    }


def _clauses(d: AgreementData) -> list[tuple[str, list[str]]]:
    place = ", ".join(x for x in (d.locality, d.city, d.state) if x)
    area = f" having a built-up area of about {d.area_sqft.normalize():f} sq. ft." if d.area_sqft else ""
    rent, deposit = inr(d.rent_amount), inr(d.deposit_amount)
    has_conditions = bool((d.owner_conditions or "").strip())
    kerala = (d.state or "").strip().casefold() == "kerala"
    clauses: list[tuple[str, list[str]]] = [
        ("Parties", [
            f"This Agreement is made on the date of signing below between <b>{_clean(d.owner_name, 'owner name')}</b> "
            f"(the \"Owner\"), address: ______________________________________________, and "
            f"<b>{_clean(d.tenant_name, 'tenant name')}</b> (the \"Tenant\"), "
            f"address: ______________________________________________.",
            "Identity document type and number are to be noted by each party on the signed copy; RentMove does not "
            "collect or store them."]),
        ("Premises", [
            f"The Owner lets and the Tenant takes on rent the {_clean(d.property_type.lower(), 'property type')} "
            f"described as <b>{_clean(d.property_title, 'property title')}</b>, situated at {_clean(place, 'location')}"
            f"{area} (the \"Premises\"). Full postal address: ______________________________________________."]),
        ("Term", [
            f"The tenancy is for a fixed term of eleven (11) months or less, beginning on <b>{fmt_date(d.start_date)}</b> "
            f"and ending on <b>{fmt_date(d.end_date)}</b>. It does not renew automatically. Any renewal needs a fresh "
            f"written agreement signed by both parties."]),
        ("Rent", [
            f"The Tenant shall pay monthly rent of <b>{rent}</b> ({inr_words(d.rent_amount)}), in advance, on or before "
            f"day {d.billing_day} of each month. Rent for a first or last part-month is pro-rated by days. "
            f"Payments should be made through RentMove or by a traceable bank or UPI transfer, and a receipt kept."
            + _late_fee_sentence(d)]),
        ("Security deposit", [
            f"The Tenant has paid or will pay an interest-free refundable security deposit of <b>{deposit}</b> "
            f"({inr_words(d.deposit_amount) if d.deposit_amount > 0 else 'Nil'}). "
            f"<i>(Default)</i> The Owner shall refund it within {DEFAULT_DEPOSIT_REFUND_DAYS} days after the Tenant "
            f"vacates and hands back the Premises, after deducting only unpaid rent, unpaid utility charges and the "
            f"cost of damage beyond normal wear and tear, with a written statement of each deduction."]),
        ("Utilities and charges", [
            "<i>(Default)</i> The Tenant pays electricity, water, internet and any society or maintenance charges "
            "for the period of occupation, as billed"
            + (", unless the Owner's additional conditions below say otherwise." if has_conditions else ".")]),
        ("Use of the Premises", [
            "<i>(Default)</i> The Premises shall be used only as a private residence. The Tenant shall not sub-let or part "
            "with possession without the Owner's written consent, shall not carry on any unlawful activity, and shall "
            "not make structural changes without the Owner's written consent."]),
        ("Repairs and upkeep", [
            "<i>(Default)</i> The Owner is responsible for structural repairs and for fixtures and fittings failing through "
            "ordinary use. The Tenant keeps the Premises clean and bears the cost of damage caused by the Tenant "
            "or the Tenant's visitors."]),
        ("Inspection", [
            "<i>(Default)</i> The Owner may inspect the Premises at a reasonable time after giving the Tenant at least "
            "24 hours' notice, except in an emergency."]),
        ("Early termination and notice", [
            f"Either party may end the tenancy before the end date by giving "
            f"{d.notice_days} days' written notice. If rent remains unpaid for more than "
            f"{DEFAULT_NOTICE_DAYS} days after it is due, the Owner may end the tenancy by written notice. "
            f"On ending, the Tenant shall give vacant possession in the condition received, fair wear and tear excepted."]),
    ]
    clauses.append(("Stamp duty and registration", [
        (f"Stamp duty of <b>{inr(STAMP_DUTY_INR)}</b> ({inr_words(STAMP_DUTY_INR)}) applies to this Agreement as a lease "
         "for a term less than one year (Kerala Stamp Act, 1959, Schedule No. 33(a), as substituted by the Kerala "
         "Finance Act, 2024). Registration is not compulsory for a lease of less than one year, but the parties may register it. "
         if kerala else
         f"Stamp duty applies to this Agreement at the rate in force in {_clean(d.state, 'state')}. ")
        + "<i>(Default)</i> The Owner and the Tenant bear it equally. The parties shall execute this Agreement on stamp paper "
          "or by e-stamp of the correct value, and shall confirm with a licensed advocate or the Registration Department "
          "whether registration is also required for this tenancy before signing."]))
    if has_conditions:
        clauses.append(("Owner's additional conditions", [
            "The following conditions were stated in the listing and form part of this Agreement:",
            _clean(d.owner_conditions, "owner conditions")]))
    if (d.tenant_requests or "").strip():
        clauses.append(("Tenant's requests (not terms)", [
            "The Tenant recorded the following requests. They are noted for discussion and are <b>not</b> part of "
            "this Agreement unless both parties add them in writing:",
            _clean(d.tenant_requests, "tenant requests")]))
    clauses += [
        ("Governing law and disputes", [
            f"This Agreement is governed by the laws of India. The parties shall first try to settle any dispute by "
            f"discussion; failing that, the courts at {_clean(d.city, 'city')}, {_clean(d.state, 'state')} shall have "
            f"jurisdiction."]),
        ("RentMove's role", [
            "RentMove is a technology platform that helped prepare this document. It is not a party to this Agreement, "
            "does not give legal advice, and does not verify the parties, the Premises or any signature. Any "
            "sandbox e-signature shown on the platform is a demonstration and is not legally binding."]),
    ]
    return clauses


def _signature_block(st):
    line = "_" * 34
    rows = [
        [Paragraph("<b>OWNER</b>", st["body"]), Paragraph("<b>TENANT</b>", st["body"])],
        [Paragraph(line + "<br/>Signature", st["small"]), Paragraph(line + "<br/>Signature", st["small"])],
        [Paragraph("Name: ______________________", st["small"]), Paragraph("Name: ______________________", st["small"])],
        [Paragraph("Date: ______________________", st["small"]), Paragraph("Date: ______________________", st["small"])],
        [Paragraph("<b>WITNESS 1</b>", st["body"]), Paragraph("<b>WITNESS 2</b>", st["body"])],
        [Paragraph("Name and address: ____________________<br/>Signature: _______________________", st["small"]),
         Paragraph("Name and address: ____________________<br/>Signature: _______________________", st["small"])],
    ]
    t = Table(rows, colWidths=[85 * mm, 85 * mm])
    t.setStyle(TableStyle([("VALIGN", (0, 0), (-1, -1), "TOP"), ("TOPPADDING", (0, 0), (-1, -1), 8)]))
    return t


def make_canvas(label: str, initials: bool = False):
    """Footer on every page: a label (draft) or initial lines for both parties (stamp paper), and page x of y."""
    class NumberedCanvas(canvas.Canvas):
        def __init__(self, *a, **k):
            super().__init__(*a, **k)
            self._pages: list[dict] = []

        def showPage(self):
            self._pages.append(dict(self.__dict__))
            self._startPage()

        def save(self):
            total = len(self._pages)
            for state in self._pages:
                self.__dict__.update(state)
                self.setFont("Helvetica", 8)
                self.setFillColor(colors.HexColor("#666666"))
                width = self._pagesize[0]
                if initials:
                    self.drawString(20 * mm, 11 * mm, "Owner's initials: __________      Tenant's initials: __________")
                    self.drawString(20 * mm, 7 * mm, label)
                else:
                    self.drawString(20 * mm, 11 * mm, label)
                self.drawRightString(width - 20 * mm, 11 * mm, f"Page {self._pageNumber} of {total}")
                super().showPage()
            super().save()
    return NumberedCanvas


def _late_fee_sentence(d: AgreementData) -> str:
    """The agreed late fee, if any, as a sentence appended to the rent clause."""
    if d.late_fee_type not in ("FLAT", "PERCENT") or d.late_fee_value <= 0:
        return ""
    fee = (f"<b>{inr(d.late_fee_value)}</b>" if d.late_fee_type == "FLAT"
           else f"<b>{d.late_fee_value.normalize():f}% of that month's rent</b>")
    days = d.late_fee_grace_days
    return (f" If rent remains unpaid {days} day{'' if days == 1 else 's'} after it is due, a one-time late fee of {fee} "
            f"is added to that month's rent. No further interest or penalty is charged.")


def build_agreement_pdf(d: AgreementData, layout: str = "draft", paper: str = "A4",
                        stamp_space_mm: float | None = None) -> bytes:
    """Render the agreement.

    layout "draft": a review copy with the DRAFT notice, on A4.
    layout "stamp_paper": the same clauses laid out to print on non-judicial stamp paper. Page 1 leaves
    the top `stamp_space_mm` blank for the printed stamp, every page has initial lines for both parties,
    and the document ends with an attestation and witness block. It is still RentMove's template, so the
    parties should have it reviewed before signing.
    """
    validate(d)
    if layout not in LAYOUTS:
        raise AgreementError(f"layout must be one of {', '.join(LAYOUTS)}")
    paper = (paper or "A4").upper()
    if paper not in PAPER_SIZES:
        raise AgreementError(f"paper must be one of {', '.join(PAPER_SIZES)}")
    if layout == "draft" and paper != "A4":
        raise AgreementError("the review draft is A4 only; choose the stamp-paper layout for other sizes")
    stamp = layout == "stamp_paper"
    space = float(stamp_space_mm if stamp_space_mm is not None else DEFAULT_STAMP_SPACE_MM[paper])
    if stamp and not STAMP_SPACE_RANGE_MM[0] <= space <= STAMP_SPACE_RANGE_MM[1]:
        raise AgreementError(f"stamp space must be between {STAMP_SPACE_RANGE_MM[0]} and {STAMP_SPACE_RANGE_MM[1]} mm")

    st = _styles()
    story = [Paragraph("RESIDENTIAL RENT AGREEMENT", st["title"]),
             Paragraph("Fixed term of 11 months or less", st["sub"])]
    if stamp:
        story += [Paragraph(f"RentMove reference {d.agreement_id}", st["sub"]), Spacer(1, 6)]
    else:
        story += [
            Paragraph(f"Draft prepared {fmt_date(d.generated_on or dt.date.today())} · RentMove reference {d.agreement_id} "
                      f"· status {escape(d.status)}", st["sub"]),
            Spacer(1, 6),
            Paragraph("<b>DRAFT FOR REVIEW. NOT LEGAL ADVICE.</b> This draft is not stamped, registered or signed. "
                      "Stamp duty and registration rules depend on the state and the term, so confirm them with a licensed "
                      "advocate or the sub-registrar before signing. Clauses marked <i>(Default)</i> are standard starting "
                      "terms that the parties may change.", st["notice"]),
        ]
    for i, (heading, paras) in enumerate(_clauses(d), start=1):
        story.append(Paragraph(f"{i}. {heading}", st["h"]))
        story.extend(Paragraph(p, st["body"]) for p in paras)
    closing = ("IN WITNESS WHEREOF the Owner and the Tenant have signed this Agreement, and initialled every page, "
               "on the date and at the place written below, in the presence of the witnesses."
               if stamp else "Signed by the parties on the date and at the place written below:")
    story += [Spacer(1, 10), Paragraph(closing, st["body"]),
              Paragraph("Place: ______________________", st["body"]),
              KeepTogether([_signature_block(st)])]

    buf = io.BytesIO()
    title = f"Rent agreement {'for stamp paper' if stamp else 'draft'} {d.agreement_id}"
    if not stamp:
        doc = SimpleDocTemplate(buf, pagesize=A4, leftMargin=20 * mm, rightMargin=20 * mm, topMargin=18 * mm,
                                bottomMargin=20 * mm, title=title, author="RentMove")
        doc.build(story, canvasmaker=make_canvas(f"RentMove draft agreement #{d.agreement_id} - not legal advice"))
        return buf.getvalue()

    size = PAPER_SIZES[paper]
    left, right, top, bottom = 20 * mm, 20 * mm, 18 * mm, 24 * mm  # bottom leaves room for the initials line
    width = size[0] - left - right
    first = Frame(left, bottom, width, size[1] - bottom - space * mm, id="below-stamp")
    later = Frame(left, bottom, width, size[1] - bottom - top, id="full")
    doc = BaseDocTemplate(buf, pagesize=size, title=title, author="RentMove",
                          pageTemplates=[PageTemplate("first", [first], autoNextPageTemplate="later"),
                                         PageTemplate("later", [later])])
    doc.build(story, canvasmaker=make_canvas(f"RentMove reference {d.agreement_id}", initials=True))
    return buf.getvalue()
