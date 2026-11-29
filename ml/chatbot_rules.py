"""Literal routing before accent-insensitive SVM inference; no customer data access."""
import re
import unicodedata
from printkraft_runtime import normalize_text

ORDER_CODE = re.compile(r'\bPK-\d{8}-\d{6}\b', re.I)


def contains(text, *phrases):
    padded = ' ' + text + ' '
    return any(' ' + phrase + ' ' in padded for phrase in phrases)


def understood(question):
    text = normalize_text(question.replace('_', ' '))
    aliases = {'sp': 'san pham', 'dh': 'don hang', 'tt': 'thanh toan'}
    return ' '.join(aliases.get(token, token) for token in text.split())


def order_lookup(question):
    if ORDER_CODE.search(question):
        return True
    q = understood(question)
    if contains(q, 'zalopay', 'thanh toan', 'giao dich') and contains(q, 'bi tru', 'tru tien', 'loi thanh toan', 'chua cap nhat', 'that bai'):
        return False
    if contains(q, 'phi ship', 'phi van chuyen', 'chinh sach', 'huong dan', 'lam sao', 'cach', 'bao lau', 'may ngay',
                'cong khai', 'yeu cau huy', 'yeu cau doi', 'doi tra', 'hoan tien', 'tra hang', 'bao hanh', 'hang loi', 'khieu nai'):
        return False
    if contains(q, 'don nao', 'nhung don', 'cac don', 'don cua toi', 'don hang cua toi', 'don da dat', 'kiem tra don', 'xem don', 'theo doi don', 'trang thai don'):
        return True
    return contains(q, 'don', 'don hang') and contains(q, 'da giao', 'chua giao', 'dang giao', 'da huy', 'bi huy',
            'da hoan thanh', 'chua hoan thanh', 'da xac nhan', 'dang xu ly', 'dang san xuat', 'cho thanh toan',
            'da thanh toan', 'chua thanh toan', 'da dat coc')


def semantic_intent(question):
    q = understood(question)
    accented = re.sub(r'\s+', ' ', re.sub(r'[^\w\s]', ' ', unicodedata.normalize('NFC', question).lower().replace('_', ' '))).strip()
    if order_lookup(question):
        return 'order_tracking'
    cup, deposit = contains(accented, 'cốc'), contains(accented, 'cọc')
    coc = contains(q, 'coc')
    if cup or deposit or coc:
        if contains(q, 'hoan coc', 'tra coc', 'hoan tien', 'doi tra', 'tra hang', 'hang loi', 'bi nut', 'bi vo'):
            return 'return_refund'
        if contains(q, 'them vao gio', 'gio hang', 'sua so luong', 'xoa san pham'):
            return 'cart_checkout'
        if contains(q, 'doi dia chi', 'dia chi mac dinh', 'dang nhap', 'quen mat khau'):
            return 'account'
        if contains(q, 'nhan vien', 'lien he', 'nhan tin'):
            return 'human_support'
    payment = contains(q, 'thanh toan', 'zalopay', 'tien coc', 'phi coc', 'cod') or (
        not cup and contains(q, 'dat coc') and not contains(q, 'coc su', 'coc nhua', 'coc in hinh'))
    if deposit or (not cup and payment and coc):
        return 'payment'
    if cup or (coc and not payment and contains(q, 'coc su', 'coc nhua', 'coc in hinh', 'in coc', 'mua coc', 'tim coc', 'san pham', 'co ban', 'ly')):
        return 'payment' if payment else 'products'
    if q == 'ly' or contains(q, 'ly su'):
        return 'products'
    if coc:
        return 'clarification'
    return None
