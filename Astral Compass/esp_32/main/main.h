#pragma once

#include <Arduino.h>

#define LED_R 18
#define LED_G 19
#define LED_B 21
#define LED_STATUS 2
#define S1_EN 12
#define S1_DIR 26
#define S1_STEP 15
#define S2_EN 13
#define S2_DIR 25
#define S2_STEP 4
#define ACC_SCL 22
#define ACC_SDA 23
#define LASER 5
#define LM1 14
#define LM2 27
#define SERIAL_TX 17
#define SERIAL_RX 16

struct opticalTrackerConfig {
  int GRID_COLS = 5;
  int GRID_ROWS = 4;
  int MAX_FEATURES = GRID_COLS * GRID_ROWS;
  int CELL_MARGIN = 4;
  int LK_WINDOW = 3; 
  int LK_ITERATIONS = 3;
  int SEARCH_RADIUS = 6;
  float OUTLIER_KEEP_FRACTION = 0.7f;
  float FOCAL_PX = 137.5f;
  float CX = 160 / 2.0f;
  float CY = 120 / 2.0f;
  int MIN_GRADIENT = 40;
  int MIN_POINTS = 5;
};

enum class m_Status {
    INIT, PAIRING, PAIRED, TRACKING, IDLE, CAL
};
enum class m_CalStatus {
    INIT, RUNNING, CALIBRATED
};

volatile extern m_Status status;
extern float northOffset, bz, declination;
extern QueueHandle_t bleSerialCommQueue;

inline std::unordered_map<TaskHandle_t, uint32_t> taskStackMap;
inline SemaphoreHandle_t taskMapMutex = xSemaphoreCreateMutex();

inline BaseType_t taskCreateTracked(TaskFunction_t fn, const char* name, uint32_t stack, void* arg, UBaseType_t prio, TaskHandle_t* out = nullptr) {
  TaskHandle_t h = nullptr;
  BaseType_t r = xTaskCreate(fn, name, stack, arg, prio, &h);
  if (r == pdPASS) {
    xSemaphoreTake(taskMapMutex, portMAX_DELAY);
    taskStackMap[h] = stack;
    xSemaphoreGive(taskMapMutex);
    if (out) *out = h;
  }
  return r;
}

void UpdateStatus(m_Status s);
void BlinkStatusLED();
void Calibrate(void *pvParameters);
void serialPrint(char* data);
void serialPrintln(char* data);
void startFrameProcessing();
void cancelMagCalibration();
void cancelFocalCalibration();

class SharedReader {
public: 
    SharedReader(HardwareSerial& s)
        : serial(s), index(0), length(32), serialMutex(xSemaphoreCreateMutex())
    {
        buffer = new String[length]();
    }

    ~SharedReader() {
        delete[] buffer;
    }

    String read(int &i) {        
        if (xSemaphoreTake(serialMutex, pdMS_TO_TICKS(100)) != pdTRUE) {
            return "";
        }

        String value;
        if(i == -1)
            i = index;

        if(i == index) {
            value = serial.readStringUntil('\n');
            if(value.length() == 0) {
                xSemaphoreGive(serialMutex);
                return value;
            }

            buffer[index] = value;
            index = ++index % length;
        }
        
        value = buffer[i];
        i = ++i % length;
        xSemaphoreGive(serialMutex);
        return value;
    }
private:
    int index, length;
    String* buffer;
    HardwareSerial& serial;
    QueueHandle_t serialMutex;
};