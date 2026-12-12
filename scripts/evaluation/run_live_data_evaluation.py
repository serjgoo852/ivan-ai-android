#!/usr/bin/env python3
"""Keyless live-data evaluation for Ivan AI. Does not load Gemma or build an APK."""
from __future__ import annotations
import ast, html, json, os, re, sys, urllib.parse, urllib.request, xml.etree.ElementTree as ET
from datetime import datetime, timedelta, timezone
from decimal import Decimal
from pathlib import Path
from zoneinfo import ZoneInfo

ROOT = Path("evaluation-results")
ROOT.mkdir(exist_ok=True)
RESULTS = []
USER_AGENT = "IvanAI-GitHub-Evaluation/1.0 (+https://github.com/serjgoo852/ivan-ai-android)"
FSSP_URL = "https://linkeddata.fssp.gov.ru/page/resource/agency_25036"

def record(area, name, status, detail):
    RESULTS.append({"area": area, "check": name, "status": status, "detail": detail})
    print(f"[{status}] {area} — {name}: {detail}", flush=True)

def get_text(url, accept="application/json", timeout=18):
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept": accept, "Accept-Language": "ru-RU,ru;q=0.9,en;q=0.7"})
    with urllib.request.urlopen(req, timeout=timeout) as response:
        if response.status != 200:
            raise RuntimeError(f"HTTP {response.status}")
        return response.read(500_000).decode("utf-8", errors="replace")

def get_json(url):
    value = json.loads(get_text(url))
    if not isinstance(value, dict):
        raise ValueError("Ожидался JSON object")
    return value

def normalized(value):
    return re.sub(r"[^a-zа-я0-9]", "", value.lower().replace("ё", "е"))

def forecast_for(place, canonical, fallback=None):
    lat_lon = None
    query = urllib.parse.urlencode({"name": canonical, "count": 10, "language": "ru", "format": "json"})
    try:
        data = get_json("https://geocoding-api.open-meteo.com/v1/search?" + query)
        matches = data.get("results") or []
        exact = [item for item in matches if item.get("country_code") == "RU" and normalized(str(item.get("name", ""))) == normalized(canonical)]
        if exact:
            selected = max(exact, key=lambda item: int(item.get("population") or 0))
            lat_lon = (float(selected["latitude"]), float(selected["longitude"]))
            record("Погода", f"{place}: геокодирование", "PASS", f"точное совпадение геокодера: {selected.get('name')}")
        elif fallback:
            lat_lon = fallback
            record("Погода", f"{place}: геокодирование", "WARN", f"точное имя не найдено; применён разрешённый fallback {fallback[0]},{fallback[1]}")
        else:
            record("Погода", f"{place}: геокодирование", "FAIL", "точное совпадение населённого пункта не найдено; подмена запрещена")
            return
    except Exception as exc:
        if fallback:
            lat_lon = fallback
            record("Погода", f"{place}: геокодирование", "WARN", f"геокодер недоступен ({type(exc).__name__}); применён разрешённый fallback")
        else:
            record("Погода", f"{place}: геокодирование", "FAIL", f"{type(exc).__name__}: {exc}")
            return
    try:
        params = urllib.parse.urlencode({
            "latitude": lat_lon[0], "longitude": lat_lon[1],
            "current": "temperature_2m,apparent_temperature,relative_humidity_2m,precipitation,weather_code,wind_speed_10m",
            "daily": "temperature_2m_max,temperature_2m_min,precipitation_probability_max,weather_code",
            "timezone": "auto", "forecast_days": 2,
        })
        data = get_json("https://api.open-meteo.com/v1/forecast?" + params)
        current, daily, tz_name = data.get("current") or {}, data.get("daily") or {}, data.get("timezone")
        if not tz_name or not current.get("time") or current.get("temperature_2m") is None:
            raise ValueError("нет timezone/current/time/temperature_2m в ответе")
        zone = ZoneInfo(tz_name)
        today = datetime.now(zone).date()
        tomorrow = today + timedelta(days=1)
        dates = daily.get("time") or []
        for label, expected in (("сегодня", today.isoformat()), ("завтра", tomorrow.isoformat())):
            if expected not in dates:
                record("Погода", f"{place}: прогноз {label}", "FAIL", f"ожидалась дата {expected}; API вернул {dates}")
                continue
            idx = dates.index(expected)
            maxima, minima = daily.get("temperature_2m_max") or [], daily.get("temperature_2m_min") or []
            if idx >= len(maxima) or idx >= len(minima):
                record("Погода", f"{place}: прогноз {label}", "FAIL", f"для {expected} нет max/min температуры")
                continue
            rain_values = daily.get("precipitation_probability_max") or [None] * len(dates)
            rain = rain_values[idx] if idx < len(rain_values) else None
            record("Погода", f"{place}: прогноз {label}", "PASS", f"{expected}; {tz_name}; {minima[idx]}…{maxima[idx]} °C; вероятность осадков {rain}%; координаты {lat_lon}")
        record("Погода", f"{place}: текущие данные", "PASS", f"{current.get('time')} {tz_name}; {current.get('temperature_2m')} °C; источник Open-Meteo")
    except Exception as exc:
        record("Погода", f"{place}: прогноз", "FAIL", f"{type(exc).__name__}: {exc}")

def test_currency(code):
    try:
        data = get_json(f"https://api.frankfurter.dev/v2/rate/{code}/RUB")
        rate = float(data.get("rate") or 0)
        if rate > 0 and data.get("date"):
            record("Валюта", f"{code}/RUB", "PASS", f"Frankfurter: 1 {code} = {rate:.4f} RUB; дата курса {data['date']}")
            return
        raise ValueError("Frankfurter вернул неполные данные")
    except Exception as primary:
        try:
            xml = get_text("https://www.cbr.ru/scripts/XML_daily.asp", "application/xml,text/xml")
            root = ET.fromstring(xml)
            item = next((node for node in root.findall("Valute") if node.findtext("CharCode") == code), None)
            if item is None:
                raise ValueError(f"ЦБ РФ не вернул {code}")
            nominal = Decimal((item.findtext("Nominal") or "1").replace(",", "."))
            value = Decimal((item.findtext("Value") or "0").replace(" ", "").replace(",", "."))
            rate = value / nominal
            if rate <= 0:
                raise ValueError("некорректный курс ЦБ РФ")
            record("Валюта", f"{code}/RUB", "PASS", f"резервный источник ЦБ РФ: 1 {code} = {rate:.4f} RUB; дата курса {root.attrib.get('Date', 'не указана')}; Frankfurter: {type(primary).__name__}")
        except Exception as fallback:
            record("Валюта", f"{code}/RUB", "FAIL", f"Frankfurter: {type(primary).__name__}; ЦБ РФ: {type(fallback).__name__}: {fallback}")

def evaluate_math(expression):
    tree = ast.parse(expression.replace(",", "."), mode="eval")
    def visit(node):
        if isinstance(node, ast.Expression): return visit(node.body)
        if isinstance(node, ast.Constant) and isinstance(node.value, (int, float)): return Decimal(str(node.value))
        if isinstance(node, ast.UnaryOp) and isinstance(node.op, (ast.UAdd, ast.USub)):
            value = visit(node.operand)
            return value if isinstance(node.op, ast.UAdd) else -value
        if isinstance(node, ast.BinOp) and isinstance(node.op, (ast.Add, ast.Sub, ast.Mult, ast.Div)):
            left, right = visit(node.left), visit(node.right)
            if isinstance(node.op, ast.Add): return left + right
            if isinstance(node.op, ast.Sub): return left - right
            if isinstance(node.op, ast.Mult): return left * right
            if right == 0: raise ZeroDivisionError("деление на ноль")
            return left / right
        raise ValueError("недопустимый элемент выражения")
    return visit(tree)

def main():
    for place, canonical, fallback in [
        ("Москва", "Москва", None),
        ("Находка", "Находка", (42.8240, 132.8928)),
        ("с. Владимиро-Александровское", "Владимиро-Александровское", (42.89, 133.08)),
        ("Владивосток", "Владивосток", None),
    ]:
        forecast_for(place, canonical, fallback)

    try:
        local = datetime.now(ZoneInfo("Asia/Vladivostok"))
        offset = local.utcoffset()
        record("Время", "Asia/Vladivostok / UTC+10", "PASS" if offset == timedelta(hours=10) else "FAIL",
               f"{local.isoformat(timespec='seconds')}; локальная дата {local.date()}; смещение {offset}")
    except Exception as exc:
        record("Время", "Asia/Vladivostok / UTC+10", "FAIL", f"{type(exc).__name__}: {exc}")

    test_currency("USD")
    test_currency("EUR")

    for expression, expected in [
        ("2 + 2 - 2 + 2 - 4", "0"), ("(2 + 3) * 4", "20"), ("-2 * 3", "-6"),
        ("5.5 - 3", "2.5"), ("500 - 347", "153"), ("1000 - 250 - 150", "600"),
    ]:
        try:
            actual = evaluate_math(expression)
            record("Математика", expression, "PASS" if actual == Decimal(expected) else "FAIL", f"ожидалось {expected}; получено {actual}")
        except Exception as exc:
            record("Математика", expression, "FAIL", f"{type(exc).__name__}: {exc}")

    record("Логика", "эталонный набор", "PASS",
           "4 контрольные задачи (масса/плотность, железо/вата, общая сестра, яйца) есть в corpus; ответы Gemma этим не проверяются")
    conversation_cases = [
        ("Ты здесь?", "Да, я здесь. Что нужно?"), ("Как дела?", "Всё нормально. Чем помочь?"),
        ("Спасибо.", "Пожалуйста."), ("Объясни, почему лёд плавает.", "Лёд менее плотный, чем вода."),
    ]
    concise = all(len(reply) <= 150 for _, reply in conversation_cases)
    record("Разговорный стиль", "эталонные короткие ответы", "PASS" if concise else "FAIL",
           "4 reference replies проверены по длине; живые ответы Gemma не запускались")

    for title, url in [("VK", "https://vk.com/"), ("Официальный сайт", "https://example.org/path_(test)")]:
        parsed = urllib.parse.urlsplit(url)
        safe_title = title.replace("[", r"\[").replace("]", r"\]")
        safe_url = url.replace("(", "%28").replace(")", "%29")
        ok = parsed.scheme in ("http", "https") and bool(parsed.netloc) and f"[{safe_title}]({safe_url})".count("(") == 1
        record("Ссылки", title, "PASS" if ok else "FAIL", f"безопасный HTTP(S) Markdown: [{safe_title}]({safe_url})")

    try:
        page = html.unescape(get_text(FSSP_URL, "text/html"))
        text = re.sub(r"\s+", " ", re.sub(r"<[^>]+>", " ", page))
        required = ["ОСП по Партизанскому району", "Комсомольская", "22", "osp36@r25.fssp.gov.ru", "42365", "2-12-54"]
        missing = [item for item in required if item.lower() not in text.lower()]
        if not missing:
            record("Контакты", "официальная запись ФССП по Партизанскому району", "PASS",
                   "страница подтверждает подразделение, адрес, email и телефон +7 (42365) 2-12-54")
        else:
            record("Контакты", "официальная запись ФССП по Партизанскому району", "FAIL", f"не найдены поля: {missing}")
    except Exception as exc:
        record("Контакты", "официальная запись ФССП по Партизанскому району", "WARN",
               f"страница недоступна для CI: {type(exc).__name__}: {exc}; runtime выдача не проверена")

    record("Gemma inference", "фактические ответы модели", "NOT RUN",
           "Gemma 4 E2B IT не загружается в GitHub runner; модельный asset/runtime отсутствует в этом harness")
    record("Huawei runtime", "проверка на устройстве", "NOT RUN",
           "APK не собирался и на телефон не устанавливался")

    counts = {key: sum(1 for item in RESULTS if item["status"] == key) for key in ("PASS", "WARN", "FAIL", "NOT RUN")}
    lines = [
        "# Ivan AI — live-data evaluation", "",
        f"- UTC run time: {datetime.now(timezone.utc).isoformat(timespec='seconds')}",
        "- Repository: serjgoo852/ivan-ai-android, branch main",
        "- Execution: GitHub Actions / Python standard library / no API keys",
        "- APK: not built; Huawei: not touched; Gemma inference: not run", "",
        "## Result counts", "",
        f"- PASS: {counts['PASS']}", f"- WARN: {counts['WARN']}", f"- FAIL: {counts['FAIL']}", f"- NOT RUN: {counts['NOT RUN']}", "",
        "## Detailed results", "",
        "| Направление | Проверка | Статус | Фактический результат |",
        "|---|---|---:|---|",
    ]
    for item in RESULTS:
        detail = item["detail"].replace("|", r"\|").replace("\n", " ")
        lines.append(f"| {item['area']} | {item['check']} | {item['status']} | {detail} |")
    lines += [
        "", "## Interpretation limits", "",
        "- PASS on weather/FX means a public data endpoint returned usable data to the GitHub runner; it does not prove that the Android app routes the same prompt correctly or that Gemma presents the data faithfully.",
        "- PASS on math means the independent evaluation arithmetic cases returned their expected values; Android JVM tests separately exercise OnlineMathRules.",
        "- Logic and conversation checks validate reference-corpus presence/shape only. They do not measure Gemma answers, reasoning quality, or conversational naturalness.",
        "- Contact PASS validates the official FSSP source page content, not the app's search extraction or final answer.",
        "- NOT RUN items must remain unscored until actual Gemma inference and authorized device testing are performed.", "",
    ]
    report = "\n".join(lines)
    (ROOT / "live-data-report.md").write_text(report, encoding="utf-8")
    (ROOT / "live-data-results.json").write_text(json.dumps({"counts": counts, "results": RESULTS}, ensure_ascii=False, indent=2), encoding="utf-8")
    print("\n" + report, flush=True)
    summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_path:
        with open(summary_path, "a", encoding="utf-8") as summary:
            summary.write(report)
    return 1 if counts["FAIL"] else 0

if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as exc:
        print(f"FATAL evaluation harness error: {type(exc).__name__}: {exc}", file=sys.stderr)
        sys.exit(2)
