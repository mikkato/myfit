#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Сборка golden-фикстуры GDPR-дампа Huawei Health для HuaweiHealthZipImporter.

Схема — по docs/DATA-SOURCES.md §2 (BLOCKER-разметка) и по фикстурам
JordyThien/Huawei-Health-Importer (MIT, см. ATTRIBUTION.txt): массив записей
{type, appType, deviceCode, recordId, startTime, endTime, timeZone '+0300',
samplePoints:[{key, value, startTime, endTime, unit}]}; startTime — epoch-ms.

Результат: core/health/src/test/resources/huawei_gdpr_golden.zip (детерминированно).
Запуск: python tests/golden/huawei/build_golden.py   (из корня репозитория)
"""
import json
import os
import zipfile
from datetime import datetime, timedelta, timezone

TZ = timezone(timedelta(hours=3))  #TimeZone дампа '+0300'
ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", ".."))
OUT = os.path.join(ROOT, "core", "health", "src", "test", "resources", "huawei_gdpr_golden.zip")


def ms(*, day, h, mi=0):
    """epoch-ms для локального времени +03:00 (день = день в зоне дампа)."""
    return int(datetime(2026, 12, day, h, mi, tzinfo=TZ).timestamp() * 1000)


def sp(key, value, st, en=None):
    return {"endTime": en if en is not None else st, "key": key, "startTime": st,
            "unit": "0", "value": value}


def health_record(rec_type, points, tz="+0300"):
    return {"appType": 1, "dataId": 0, "deviceCode": 100000002,
            "endTime": max(p["endTime"] for p in points), "healthDataSource": 0,
            "mergedFlag": 0, "recordId": "GoldenAAAAAAAAAAAAAAAAAAAA==",
            "samplePoints": points, "startTime": min(p["startTime"] for p in points),
            "timeZone": tz, "type": rec_type}


# ── Health detail data & description ─────────────────────────────────────────
weight_json = lambda kg, bf: json.dumps(
    {"age": 30, "bmi": 24.1, "bodyFatRate": bf, "bodyWeight": kg, "height": 175,
     "muscleMass": 55.0})
health = [
    # Вес: день 1 — 78.4/18.5; день 2 — 77.9/18.2; битый embedded-JSON и
    # 5150 «кг» (вне CHECK 20..400) — graceful skip.
    health_record(8, [
        sp("WEIGHT_BODYFAT_BROAD", weight_json(78.4, 18.5), ms(day=1, h=9)),
        sp("WEIGHT_BODYFAT_BROAD", weight_json(77.9, 18.2), ms(day=2, h=9)),
        sp("WEIGHT_BODYFAT_BROAD", '{"bodyWeight": ', ms(day=2, h=9, mi=5)),
        sp("WEIGHT_BODYFAT_BROAD", weight_json(5150.0, 18.2), ms(day=2, h=9, mi=10)),
    ]),
    # ЧСС: 4 уникальных за день 1 (60/80/100/120) + ТРИПЛ первой записи
    # (тот же key+startTime+endTime) — дедуп обязан схлопнуть.
    health_record(7, [
        sp("DATA_POINT_DYNAMIC_HEARTRATE", "60.0", ms(day=1, h=8)),
        sp("DATA_POINT_DYNAMIC_HEARTRATE", "80.0", ms(day=1, h=12)),
        sp("DATA_POINT_DYNAMIC_HEARTRATE", "100.0", ms(day=1, h=16)),
        sp("DATA_POINT_DYNAMIC_HEARTRATE", "120.0", ms(day=1, h=20)),
        sp("DATA_POINT_DYNAMIC_HEARTRATE", "60.0", ms(day=1, h=8)),
        # 01:00 3 декабря (+03) по правилу 04:00 — день «2026-12-02».
        sp("DATA_POINT_DYNAMIC_HEARTRATE", "70.0", ms(day=3, h=1)),
    ]),
    # RHR: точка 06:00+03 = 03:00 UTC — при игнорировании timeZone дампа
    # уехала бы в 2026-11-30 (граница 04:00 в UTC). Тест ловит это.
    health_record(101, [
        sp("DATA_POINT_NEW_REST_HEARTRATE", "54.0", ms(day=1, h=6)),
        sp("DATA_POINT_NEW_REST_HEARTRATE", "52.0", ms(day=2, h=6, mi=30)),
    ]),
    # SpO2: embedded JSON {avgSaturation}; битый value — graceful skip.
    health_record(203, [
        sp("BLOOD_OXYGEN_SATURATION", json.dumps({"avgSaturation": 96.0}), ms(day=1, h=9)),
        sp("BLOOD_OXYGEN_SATURATION", json.dumps({"avgSaturation": 92.0}), ms(day=1, h=18)),
        sp("BLOOD_OXYGEN_SATURATION", '{"avg', ms(day=1, h=9, mi=30)),
    ]),
    # Вода: embedded JSON {drinkWater}, мл — суммируется по дню.
    health_record(303, [
        sp("DRINK_WATER", json.dumps({"drinkWater": 250.0}), ms(day=1, h=10)),
        sp("DRINK_WATER", json.dumps({"drinkWater": 300.0}), ms(day=1, h=15)),
        sp("DRINK_WATER", json.dumps({"drinkWater": 180.0}), ms(day=2, h=12)),
    ]),
    # Стресс: алиасы STRESS_DATA {score} и STRESS {stressScore}.
    health_record(204, [
        sp("STRESS_DATA", json.dumps({"score": 40.0}), ms(day=1, h=11)),
        sp("STRESS", json.dumps({"stressScore": 44.0}), ms(day=1, h=17)),
    ]),
    # Сон (ночь 1→2 декабря, все начала спанов — до 04:00, значит день 1).
    # Дедуп: DEEP-спан 23:00→23:45 и SHALLOW-спан повторяются триплетами.
    health_record(9, [
        sp("PROFESSIONAL_SLEEP_DEEP", "", ms(day=1, h=23), ms(day=2, h=0, mi=45)),
        sp("PROFESSIONAL_SLEEP_DEEP", "", ms(day=2, h=0, mi=15), ms(day=2, h=1)),
        sp("PROFESSIONAL_SLEEP_DEEP", "", ms(day=1, h=23), ms(day=2, h=0, mi=45)),
        sp("PROFESSIONAL_SLEEP_SHALLOW", "", ms(day=2, h=0, mi=30), ms(day=2, h=2, mi=30)),
        sp("PROFESSIONAL_SLEEP_SHALLOW", "", ms(day=2, h=0, mi=30), ms(day=2, h=2, mi=30)),
        sp("PROFESSIONAL_SLEEP_DREAM", "", ms(day=2, h=2, mi=30), ms(day=2, h=3, mi=30)),
        sp("PROFESSIONAL_SLEEP_WAKE", "", ms(day=2, h=3, mi=30), ms(day=2, h=3, mi=40)),
        sp("PROFESSIONAL_SLEEP_WAKE", "", ms(day=2, h=3, mi=50), ms(day=2, h=4)),
        # Дневной сон — день 2.
        sp("PROFESSIONAL_SLEEP_NOON", "", ms(day=2, h=13), ms(day=2, h=13, mi=30)),
    ]),
    # SLEEP_RECORD: общий спан ночи (value в дампе — JSON, duration — по span).
    health_record(500005, [
        sp("SLEEP_RECORD", json.dumps({"type": 1}), ms(day=1, h=23), ms(day=2, h=7, mi=30)),
    ]),
    # Известный шум — игнорируется осознанно (файл остаётся распознанным).
    health_record(1, [
        sp("USER_HEIGHT", "180.0", ms(day=1, h=7)),
        sp("HEART_RATE_RISE_ALARM", "", ms(day=1, h=13)),
    ]),
]

# ── Sport per minute merged data & description (главный источник шагов) ─────
def sport_record(record_day, user_data):
    return {"recordDay": record_day, "sportDataUserData": user_data}


def ud(st, en, steps, distance, calorie):
    return {"appType": 1, "dataId": 0, "deviceCode": 182629895, "endTime": en,
            "mergedFlag": 0, "modifiedTime": 0, "sportBasicInfos":
                [{"altitude": 0.0, "calorie": calorie, "count": 0, "distance": distance,
                  "duration": 1, "floor": 0, "steps": steps}],
            "sportDataSource": 0, "sportType": 5, "startTime": st, "timeZone": "+0300",
            "version": 1602934026988}


rec_a = sport_record(20261201, [
    ud(ms(day=1, h=8), ms(day=1, h=8, mi=1), 120, 85, 269),
    ud(ms(day=1, h=8, mi=1), ms(day=1, h=8, mi=2), 100, 72, 250),
    ud(ms(day=1, h=8, mi=2), ms(day=1, h=8, mi=3), 80, 57, 231),
])
rec_b = sport_record(20261202, [
    ud(ms(day=2, h=9), ms(day=2, h=9, mi=1), 500, 350, 700),
    ud(ms(day=2, h=9, mi=1), ms(day=2, h=9, mi=2), 600, 430, 800),
])
# Реальный дамп триплицирует каждую запись — фиксируем это в золотом файле.
sport = [rec_a, dict(rec_a), dict(rec_a), dict(rec_b), dict(rec_b), dict(rec_b)]

# ── Motion path detail data & description (тренировки) ───────────────────────
motion = {
    "appType": 1, "attribute": "tp=lbs;lat=55.7558;lon=37.6173;t=%d;alt=150;"
                               "tp=hrs;val=128;tp=lbs;lat=55.7560;lon=37.6180;t=%d;alt=152;"
        % (ms(day=2, h=10), ms(day=2, h=10, mi=30)),
    "endTime": ms(day=2, h=10, mi=40), "pathId": "GoldenPathAAAAAAAAAAAAAAAA==",
    "sportType": 6, "startTime": ms(day=2, h=10),
    "totalCalories": 15230, "totalDistance": 3210.5, "totalSteps": 4200,
}

prefix = "HUAWEI_HEALTH_20261203/"
entries = {
    prefix + "Health detail data & description/health_detail_data_part1.json": health,
    prefix + "Sport per minute merged data & description/sport_per_minute_merged.json": sport,
    prefix + "Motion path detail data & description/motion_path_1.json": [motion, motion, motion],
    prefix + "SportsHealth data & description/summary.xls": None,  # ниже — бинарь
}

os.makedirs(os.path.dirname(OUT), exist_ok=True)
with zipfile.ZipFile(OUT, "w", zipfile.ZIP_DEFLATED) as z:
    for name, obj in entries.items():
        if obj is None:
            z.writestr(name, b"\xd0\xcf\x11\xe0-fake-old-xls-summary\x00")
        else:
            z.writestr(name, json.dumps(obj, ensure_ascii=False))
    # Битый и пустой JSON — graceful unrecognized без исключения наружу.
    z.writestr(prefix + "Health detail data & description/broken_part.json",
               '[{"samplePoints": [')
    z.writestr(prefix + "Health detail data & description/empty_part.json", "   ")
print("wrote", OUT)
