import datetime as dt
import io
import re
from decimal import Decimal

import pytest
from pypdf import PdfReader

from app.agreement import (AgreementData, AgreementError, build_agreement_pdf, inr, inr_words, max_end_date,
                           number_to_words_indian)

D = dt.date


def data(**over):
    base = dict(agreement_id=42, status="PENDING_TENANT", term_type="LONG_TERM", owner_name="Asha Menon",
                tenant_name="Rahul Nair", property_title="2BHK near Infopark", property_type="APARTMENT",
                locality="Kakkanad", city="Kochi", state="Kerala", area_sqft=Decimal("950.00"),
                start_date=D(2026, 1, 15), end_date=D(2026, 11, 14), rent_amount=Decimal("25000.00"),
                deposit_amount=Decimal("100000.00"), billing_day=5, owner_conditions="No pets. Quiet hours after 10 pm.",
                tenant_requests="Please add a ceiling fan in bedroom 2.", generated_on=D(2026, 1, 1))
    base.update(over)
    return AgreementData(**base)


def text_of(pdf: bytes) -> tuple[str, int]:
    r = PdfReader(io.BytesIO(pdf))
    pages = [p.extract_text() for p in r.pages]
    return re.sub(r"\s+", " ", " ".join(pages)), len(r.pages)


# ---- money and number helpers ----
@pytest.mark.parametrize("n,words", [
    (1, "One"), (19, "Nineteen"), (21, "Twenty-One"), (100, "One Hundred"), (1500, "One Thousand Five Hundred"),
    (25000, "Twenty-Five Thousand"), (125000, "One Lakh Twenty-Five Thousand"),
    (10_000_000, "One Crore"), (12_345_678, "One Crore Twenty-Three Lakh Forty-Five Thousand Six Hundred Seventy-Eight"),
])
def test_indian_number_words(n, words):
    assert number_to_words_indian(n) == words


@pytest.mark.parametrize("amount,text", [
    (Decimal("999"), "Rs. 999/-"), (Decimal("25000"), "Rs. 25,000/-"), (Decimal("125000"), "Rs. 1,25,000/-"),
    (Decimal("12345678"), "Rs. 1,23,45,678/-"), (Decimal("2500.50"), "Rs. 2,500.50"),
])
def test_inr_uses_indian_grouping(amount, text):
    assert inr(amount) == text


def test_inr_words_with_paise():
    assert inr_words(Decimal("25000")) == "Rupees Twenty-Five Thousand only"
    assert inr_words(Decimal("100.50")) == "Rupees One Hundred and Fifty Paise only"


@pytest.mark.parametrize("start,end", [
    (D(2026, 1, 15), D(2026, 12, 14)), (D(2026, 2, 1), D(2026, 12, 31)), (D(2026, 3, 31), D(2027, 2, 27)),
    (D(2026, 6, 10), D(2027, 5, 9)), (D(2027, 1, 1), D(2027, 11, 30)), (D(2027, 12, 31), D(2028, 11, 29)),
])
def test_max_end_date_matches_the_frontend_rule(start, end):
    assert max_end_date(start) == end


# ---- validation ----
@pytest.mark.parametrize("over,msg", [
    (dict(term_type="SHORT_TERM"), "long-term"),
    (dict(end_date=None), "end date"),
    (dict(end_date=D(2026, 1, 15)), "after the start"),
    (dict(end_date=D(2027, 1, 1)), "11 months"),
    (dict(end_date=D(2026, 12, 15)), "11 months"),  # one day over: would be a full 11 months and a day
    (dict(rent_amount=Decimal("0")), "rent"),
    (dict(billing_day=29), "billing day"),
    (dict(owner_name="അർജുൻ"), "Latin-1"),
    (dict(owner_conditions="x" * 2001), "longer"),
])
def test_invalid_data_is_refused(over, msg):
    with pytest.raises(AgreementError, match=msg):
        build_agreement_pdf(data(**over))


def test_term_at_the_limit_is_accepted():
    build_agreement_pdf(data(start_date=D(2026, 1, 15), end_date=D(2026, 12, 14)))


# ---- the document itself ----
def test_pdf_contains_the_agreed_terms():
    pdf = build_agreement_pdf(data())
    assert pdf.startswith(b"%PDF")
    text, pages = text_of(pdf)
    for needle in ["RESIDENTIAL RENT AGREEMENT", "Stamp duty and registration", "Stamp duty of Rs. 500/-",
                   "Rupees Five Hundred only", "Asha Menon", "Rahul Nair", "2BHK near Infopark", "Kakkanad, Kochi, Kerala",
                   "15 January 2026", "14 November 2026", "Rs. 25,000/-", "Twenty-Five Thousand",
                   "Rs. 1,00,000/-", "One Lakh", "day 5 of each month", "No pets. Quiet hours after 10 pm.",
                   "ceiling fan", "DRAFT FOR REVIEW. NOT LEGAL ADVICE", "not a party to this Agreement",
                   "courts at Kochi, Kerala", "WITNESS 1", "WITNESS 2"]:
        assert needle in text, needle
    assert 2 <= pages <= 4


def test_every_page_is_numbered_x_of_n():
    text, pages = text_of(build_agreement_pdf(data()))
    for i in range(1, pages + 1):
        assert f"Page {i} of {pages}" in text
    assert "RentMove draft agreement #42" in text


def test_tenant_requests_are_labelled_as_not_terms():
    text, _ = text_of(build_agreement_pdf(data()))
    assert "not part of this Agreement unless both parties add them in writing" in text


def test_optional_clauses_are_omitted_and_numbering_stays_contiguous():
    text, _ = text_of(build_agreement_pdf(data(owner_conditions=None, tenant_requests="  ")))
    assert "additional conditions" not in text and "Tenant's requests" not in text
    nums = [int(n) for n in re.findall(r"(?<![\w.])(\d{1,2})\. [A-Z][a-z]", text)]
    assert nums[:13] == list(range(1, 14))        # 13 numbered clauses, no gaps


def test_zero_deposit_reads_nil_and_does_not_crash():
    text, _ = text_of(build_agreement_pdf(data(deposit_amount=Decimal("0"))))
    assert "Nil" in text


def test_markup_in_user_text_is_shown_literally_not_interpreted():
    evil = "<b>BOLD</b> & <font size=40>BIG</font> <a href='http://x'>link</a>"
    text, _ = text_of(build_agreement_pdf(data(owner_conditions=evil)))
    assert "<b>BOLD</b>" in text and "& <font size=40>BIG</font>" in text


def test_default_clauses_are_labelled_as_defaults():
    text, _ = text_of(build_agreement_pdf(data()))
    assert text.count("(Default)") >= 6


def test_kerala_draft_states_rs_500_stamp_duty():
    text, _ = text_of(build_agreement_pdf(data(state="Kerala")))
    assert "Stamp duty of Rs. 500/- (Rupees Five Hundred only) applies" in text
    assert "execute this Agreement on stamp paper or by e-stamp" in text and "Registration Department" in text


def test_other_states_get_no_kerala_figure():
    text, _ = text_of(build_agreement_pdf(data(state="Karnataka", city="Bengaluru")))
    assert "Rs. 500/-" not in text
    assert "rate in force in Karnataka" in text


# ---------- stamp-paper layout ----------
def _top_text_y(page) -> float:
    """Highest baseline (in points from the bottom) of any text drawn on the page."""
    ys = []
    # Page position = text matrix x current transformation matrix (ReportLab platypus shifts the origin).
    page.extract_text(visitor_text=lambda text, cm, tm, fd, fs:
                      ys.append(tm[4] * cm[1] + tm[5] * cm[3] + cm[5]) if text.strip() else None)
    return max(ys)


def test_stamp_paper_leaves_the_top_of_page_one_blank():
    from reportlab.lib.units import mm
    pdf = build_agreement_pdf(data(), layout="stamp_paper")
    reader = PdfReader(io.BytesIO(pdf))
    height = float(reader.pages[0].mediabox.height)
    assert round(height) == 842  # A4
    # Nothing printed in the top 120 mm of page 1, where the stamp is.
    assert _top_text_y(reader.pages[0]) < height - 120 * mm
    # Later pages use the full sheet.
    assert _top_text_y(reader.pages[1]) > height - 30 * mm


def test_stamp_space_and_legal_paper_are_honoured():
    from reportlab.lib.units import mm
    reader = PdfReader(io.BytesIO(build_agreement_pdf(data(), layout="stamp_paper", paper="legal", stamp_space_mm=170)))
    assert round(float(reader.pages[0].mediabox.height)) == 1008  # 14 inches
    assert _top_text_y(reader.pages[0]) < 1008 - 170 * mm


def test_stamp_paper_has_initials_on_every_page_and_no_draft_banner():
    text, pages = text_of(build_agreement_pdf(data(), layout="stamp_paper"))
    assert text.count("Owner's initials") == pages >= 2
    assert "DRAFT FOR REVIEW" not in text
    for needle in ["IN WITNESS WHEREOF", "WITNESS 1", "WITNESS 2", "Stamp duty of Rs. 500/-",
                   "not a party to this Agreement", f"Page {pages} of {pages}"]:
        assert needle in text, needle


@pytest.mark.parametrize("kwargs, msg", [
    (dict(layout="poster"), "layout"),
    (dict(layout="stamp_paper", paper="A3"), "paper"),
    (dict(layout="draft", paper="LEGAL"), "A4 only"),
    (dict(layout="stamp_paper", stamp_space_mm=10), "between 60 and 200"),
    (dict(layout="stamp_paper", stamp_space_mm=250), "between 60 and 200"),
])
def test_bad_layout_options_are_refused(kwargs, msg):
    with pytest.raises(AgreementError, match=msg):
        build_agreement_pdf(data(), **kwargs)


def test_agreed_late_fee_and_notice_period_are_printed():
    text, _ = text_of(build_agreement_pdf(data(late_fee_type="FLAT", late_fee_value=Decimal("500.00"),
                                               late_fee_grace_days=5, notice_days=60)))
    assert "unpaid 5 days after it is due, a one-time late fee of" in text
    assert "500" in text.split("one-time late fee of", 1)[1][:30]
    assert "giving 60 days' written notice" in text


def test_percentage_late_fee_and_no_late_fee():
    text, _ = text_of(build_agreement_pdf(data(late_fee_type="PERCENT", late_fee_value=Decimal("2.50"), late_fee_grace_days=1)))
    assert "unpaid 1 day after it is due, a one-time late fee of 2.5% of that month's rent" in text
    text, _ = text_of(build_agreement_pdf(data()))
    assert "late fee" not in text
