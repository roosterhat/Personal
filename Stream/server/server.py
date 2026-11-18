from flask import Flask, request, send_from_directory, jsonify
from flask_cors import CORS
import os
import sys
import json
from datetime import datetime, timezone, time as dtime
import time as Time
from threading import Thread, Lock
import traceback
from hcsr04sensor import sensor as hcsr04
import board
from adafruit_dht import DHT11
import RPi.GPIO as GPIO
import mysql.connector
import ADS1x15
import random


BASE_DIR = os.path.dirname(os.path.abspath(__file__))
SETTINGS_PATH = os.path.join(BASE_DIR, "Data", "settings")


class FlaskWrapper(Flask):
    def __init__(self):
        super().__init__(__name__, static_folder='../client/build')

    def cleanup(self):
        global DHT11Sensor
        print("Cleanup", flush=True)
        if DHT11Sensor:
            print("Release DHT11 Sensor", flush=True)
            DHT11Sensor.exit()

        print("Release GPIO", flush=True)
        GPIO.cleanup((TRIG_PIN, ECHO_PIN))

app = FlaskWrapper()
cors = CORS(app)
app.config['CORS_HEADERS'] = 'Content-Type'
GPIO.setwarnings(False)
GPIO.setmode(GPIO.BCM)

DEFAULT_SETTINGS = {
    "ultrasonicPeriod": 30,
    "temperaturePeriod": 60,
    "ADSPeriod": 60,
    "temperatureUnit": "C",
    "trendlineAccuracy": 0.05,
    "batteryMin": 3,
    "batteryMax": 4.2,
}

# key -> (type, min, max)
SETTING_RULES = {
    "ultrasonicPeriod": (int, 1, 86400),
    "temperaturePeriod": (int, 2, 86400),
    "ADSPeriod": (int, 1, 86400),
    "trendlineAccuracy": (float, 0, 1),
    "batteryMin": (float, 0, 100),
    "batteryMax": (float, 0, 100),
}

settings = dict(DEFAULT_SETTINGS)
settingsLock = Lock()
sensorData = { "temperature": 15 }
DHT11Sensor = None
DEBUG = len(sys.argv) >= 2 and sys.argv[1] == 'debug'
TRIG_PIN = 14
ECHO_PIN = 15
# Credentials can be overridden with environment variables.
config = {
  'user': os.environ.get('STREAM_DB_USER', 'admin'),
  'password': os.environ.get('STREAM_DB_PASSWORD', 'password'),
  'host': os.environ.get('STREAM_DB_HOST', '127.0.0.1'),
  'database': os.environ.get('STREAM_DB_NAME', 'measurements')
}


# ---------------------------------------------------------------- helpers

def num(value, digits=2):
    """Decimal/float -> rounded float (MySQL AVG() returns Decimal, which json can't encode)."""
    return None if value is None else round(float(value), digits)

def parseIso(value):
    """ISO string (with or without a Z/offset) -> naive UTC datetime, the way rows are stored."""
    dt = datetime.fromisoformat(str(value).replace("Z", "+00:00"))
    if dt.tzinfo is not None:
        dt = dt.astimezone(timezone.utc).replace(tzinfo=None)
    return dt

def toIso(value):
    """Naive-UTC datetime/date from MySQL -> ISO string with an explicit Z so browsers don't guess the zone."""
    if not isinstance(value, datetime):
        value = datetime.combine(value, dtime.min)
    return value.replace(tzinfo=None).isoformat() + "Z"

def utcNow():
    return datetime.now(timezone.utc).replace(tzinfo=None)

def getPeriod(key, default):
    try:
        return max(int(settings.get(key, default)), 1)
    except (TypeError, ValueError):
        return default

def sleepRemaining(key, default, start):
    """Sleep for what is left of the period. Never negative (that raises ValueError and kills the thread)."""
    elapsed = (datetime.now() - start).total_seconds()
    Time.sleep(max(getPeriod(key, default) - elapsed, 0.5))

def validateSettings(body, current):
    """Returns (cleanSettings, error). Only known keys are accepted, values are coerced to numbers."""
    if not isinstance(body, dict):
        return None, "Settings must be a JSON object"

    clean = {}
    for key, (kind, lo, hi) in SETTING_RULES.items():
        if key not in body:
            continue
        try:
            value = kind(float(body[key])) if kind is int else float(body[key])
        except (TypeError, ValueError):
            return None, f"{key} must be a number"
        if value != value or value < lo or value > hi:
            return None, f"{key} must be between {lo} and {hi}"
        clean[key] = value

    if "temperatureUnit" in body:
        if body["temperatureUnit"] not in ("C", "F"):
            return None, "temperatureUnit must be C or F"
        clean["temperatureUnit"] = body["temperatureUnit"]

    merged = {**current, **clean}
    if float(merged["batteryMin"]) >= float(merged["batteryMax"]):
        return None, "batteryMin must be lower than batteryMax"
    return clean, None

def loadSettings():
    loaded = dict(DEFAULT_SETTINGS)
    with open(SETTINGS_PATH, 'r') as f:
        stored = json.loads(f.read())
    # Older settings files call the battery poll period "batteryPeriod".
    if "ADSPeriod" not in stored and "batteryPeriod" in stored:
        stored["ADSPeriod"] = stored["batteryPeriod"]
    loaded.update(stored)

    # Coerce stored values (older files kept numbers as strings); anything unusable falls back to its default.
    for key, (kind, lo, hi) in SETTING_RULES.items():
        try:
            value = kind(float(loaded[key]))
            if value != value or value < lo or value > hi:
                raise ValueError(key)
        except (TypeError, ValueError):
            print("Stored setting " + key + " invalid, using default", flush=True)
            value = DEFAULT_SETTINGS[key]
        loaded[key] = value
    if loaded.get("temperatureUnit") not in ("C", "F"):
        loaded["temperatureUnit"] = "C"
    if loaded["batteryMin"] >= loaded["batteryMax"]:
        loaded["batteryMin"], loaded["batteryMax"] = DEFAULT_SETTINGS["batteryMin"], DEFAULT_SETTINGS["batteryMax"]
    return loaded

def writeSettings(data):
    tmp = SETTINGS_PATH + ".tmp"
    with open(tmp, 'w') as f:
        f.write(json.dumps(data))
    os.replace(tmp, SETTINGS_PATH)  # atomic: a crash mid-write can't leave a half-written file


# ---------------------------------------------------------------- routes

@app.route('/', defaults={'path': ''})
@app.route('/<path:path>')
def serve(path):
    if path.startswith("api/"):
        return "Not found", 404
    if path != "" and os.path.isfile(os.path.join(app.static_folder, path)):
        return send_from_directory(app.static_folder, path)
    else:
        return send_from_directory(app.static_folder, 'index.html')

@app.route('/api/measurements', methods=["POST"])
def getMeasurments():
    body = request.get_json(force = True, silent = True)
    if not isinstance(body, dict):
        return "Invalid request body", 400

    queries = {
        "full": "SELECT value, temperature, datetime FROM data WHERE datetime >= %s AND datetime <= %s ORDER BY datetime",
        "hour": "SELECT AVG(value), AVG(temperature), TIMESTAMP(DATE(datetime), MAKETIME(HOUR(datetime), 0, 0)) AS bucket FROM data WHERE datetime >= %s AND datetime <= %s GROUP BY bucket ORDER BY bucket",
        "day": "SELECT AVG(value), AVG(temperature), DATE(datetime) AS bucket FROM data WHERE datetime >= %s AND datetime <= %s GROUP BY bucket ORDER BY bucket",
    }
    sql = queries.get(body.get("type"))
    if sql is None:
        return "type must be full, hour or day", 400
    try:
        start, end = parseIso(body["start"]), parseIso(body["end"])
    except (KeyError, ValueError):
        return "start and end must be ISO dates", 400

    try:
        with mysql.connector.connect(**config) as conn:
            with conn.cursor() as cursor:
                cursor.execute(sql, (start, end))
                data = [[num(x[0]), num(x[1]), toIso(x[2])] for x in cursor.fetchall() if x[0] is not None]
                cursor.execute("SELECT average from metadata")
                row = cursor.fetchone()
                average = float(row[0]) if row and row[0] is not None else None
                return jsonify({ "data": data, "metadata": { "average": average }})
    except Exception as ex:
        print(traceback.format_exc(), flush=True)
        return "Failed", 500

@app.route('/api/voltage', methods=["POST"])
def getBattery():
    body = request.get_json(force = True, silent = True)
    if not isinstance(body, dict):
        return "Invalid request body", 400

    try:
        with mysql.connector.connect(**config) as conn:
            with conn.cursor() as cursor:
                if body.get("type") == "range":
                    try:
                        start, end = parseIso(body["start"]), parseIso(body["end"])
                    except (KeyError, ValueError):
                        return "start and end must be ISO dates", 400
                    cursor.execute("SELECT * FROM voltage WHERE datetime >= %s AND datetime <= %s ORDER BY datetime", (start, end))
                elif body.get("type") == "current":
                    cursor.execute("SELECT * from voltage ORDER BY datetime DESC LIMIT 1")
                else:
                    return "type must be range or current", 400

                data = [[num(x[0]), num(x[1]), toIso(x[2])] for x in cursor.fetchall()]
                return jsonify(data)
    except Exception as ex:
        print(traceback.format_exc(), flush=True)
        return "Failed", 500

@app.route('/api/settings', methods=["POST"])
def saveSettings():
    global settings
    body = request.get_json(force = True, silent = True)
    if body is None:
        return 'No settings data', 400

    try:
        with settingsLock:
            clean, error = validateSettings(body, settings)
            if error:
                return error, 400
            updated = {**settings, **clean}
            writeSettings(updated)
            settings = updated
        return jsonify(updated)
    except Exception as ex:
        print(traceback.format_exc(), flush=True)
        return "Failed", 500

@app.route('/api/settings', methods=["GET"])
def retrieveSettings():
    return jsonify(settings)


# ---------------------------------------------------------------- sensor threads

def temperatureWorker():
    global DHT11Sensor, sensorData

    while True:
        try:
            print("temperatureWorker, creating DHT11", flush=True)
            DHT11Sensor = DHT11(board.D4)

            while True:
                retries = 0
                start = datetime.now()
                while True:
                    try:
                        DHT11Sensor.measure()
                        # 0 is a valid reading (0 °C), so compare against None rather than testing truthiness
                        if DHT11Sensor._temperature is None or DHT11Sensor._humidity is None:
                            raise RuntimeError("Empty sensor values")
                        sensorData["temperature"] = DHT11Sensor._temperature
                        sensorData["humidity"] = DHT11Sensor._humidity
                        break
                    except RuntimeError as error:
                        # DHT sensors routinely fail a read; retry a few times before giving up
                        retries += 1
                        if retries > 5:
                            raise Exception("Maximum retries reached")
                        Time.sleep(1)
                        continue
                sleepRemaining("temperaturePeriod", 60, start)
        except Exception as error:
            print("temperatureWorker, Error: " + str(error), flush=True)
        finally:
            try:
                if DHT11Sensor:
                    print("temperatureWorker, closing DHT11", flush=True)
                    DHT11Sensor.exit()
            except Exception as error:
                print("temperatureWorker, Error closing DHT11: " + str(error), flush=True)
        # Without this the thread used to die on its first failure; back off and rebuild the sensor.
        Time.sleep(10)

def ultrasonicWorker():
    global sensorData

    Time.sleep(random.randint(3, 10))
    try:
        sensor = hcsr04.Measurement(TRIG_PIN, ECHO_PIN)

        while True:
            start = datetime.now()
            try:
                sensor.temperature = sensorData["temperature"]
                value = sensor.raw_distance()
                if value is None:
                    raise RuntimeError("No echo received")
                with mysql.connector.connect(**config) as conn:
                    with conn.cursor() as cursor:
                        cursor.execute("INSERT INTO data VALUES (%s, %s, %s)", (value, sensorData["temperature"], utcNow()))
                        cursor.execute("SELECT (SELECT total from metadata) as total, (SELECT COUNT(value) from data) as count")
                        row = cursor.fetchone()
                        # The count already includes the row inserted above (same transaction), so don't add 1 again.
                        total = (row[0] or 0) + value
                        count = max(row[1], 1)
                        cursor.execute("UPDATE metadata SET total = %s, average = %s", (total, total / count))
                    conn.commit()
            except Exception as error:
                print("ultrasonicWorker, Error: " + str(error), flush=True)
            sleepRemaining("ultrasonicPeriod", 30, start)
    finally:
        GPIO.cleanup((TRIG_PIN, ECHO_PIN))

def ADSWorker():
    try:
        ADS = ADS1x15.ADS1115(1)
        ADS.setMode(1)
        ADS.setGain(0)
        ADS.setDataRate(0)

        while True:
            start = datetime.now()
            try:
                now = utcNow()
                batteryVoltage = ADS.toVoltage(ADS.readADC(0))
                sourceVoltage = ADS.toVoltage(ADS.readADC(1))

                with mysql.connector.connect(**config) as conn:
                    with conn.cursor() as cursor:
                        cursor.execute("INSERT INTO voltage VALUES (%s, %s, %s)", (batteryVoltage, sourceVoltage, now))
                    conn.commit()
            except Exception as error:
                print("ADSWorker, Error: " + str(error), flush=True)
            sleepRemaining("ADSPeriod", 60, start)
    except Exception as error:
         print("ADSWorker, Start up Error: " + str(error), flush=True)

def appStart():
    global settings
    print("Loading Settings", flush=True)
    settings = loadSettings()
    print("Starting Temperature Manager", flush=True)
    Thread(target=temperatureWorker, daemon=True).start()
    print("Starting Ultrasonic Manager", flush=True)
    Thread(target=ultrasonicWorker, daemon=True).start()
    print("Starting Battery Manager", flush=True)
    Thread(target=ADSWorker, daemon=True).start()
    print("Loading Complete", flush=True)
    if DEBUG:
        try:
            app.run(host='0.0.0.0', port=3001)
        finally:
            app.cleanup()
    else:
        return app


if __name__ == '__main__':
    appStart()
