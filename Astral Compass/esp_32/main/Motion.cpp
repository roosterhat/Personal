#include <main.h>
#include <Motion.h>
#include <Utils.h>

FastAccelStepperEngine engine = FastAccelStepperEngine();
FastAccelStepper *stepper_AZ = NULL, *stepper_EL = NULL;
LimitSwitch switches[2] = { { 0, LM1, 0, stepper_AZ }, { 0, LM2, 0, stepper_EL } };
float M_target[2] = { 0, 0 };
StepperStatus stepperStatus = StepperStatus::INIT;
bool M_hold = false;
SemaphoreHandle_t homingSemaphore = NULL;
QueueHandle_t limitQueue = xQueueCreate(32, sizeof(int));

FastAccelStepper *InitStepper(int step, int dir, int enable, int steps, int accel) {
  auto *stepper = engine.stepperConnectToPin(step);
  if (stepper == NULL) {
    char buffer[64];
    snprintf(buffer, 64, "ERROR: Failed to connect stepper to pin [%i]\n", step);
    serialPrintln(buffer);
  } else {
    stepper->setEnablePin(enable);
    stepper->setDirectionPin(dir);
    stepper->setAutoEnable(true);
    stepper->setSpeedInUs(steps);
    stepper->setAcceleration(accel);
  }
  return stepper;
}

void IRAM_ATTR LimitSwitchEvent(void *arg) {
  int index = (int)(intptr_t)arg;
  LimitSwitch &lswitch = switches[index];
  TickType_t now = xTaskGetTickCountFromISR();

  if (now - lswitch.lastEvent > pdMS_TO_TICKS(50)) {
    lswitch.lastEvent = now;
    lswitch.status = !((bool)digitalRead(lswitch.pin));

    BaseType_t woken = pdFALSE;
    xQueueSendFromISR(limitQueue, &index, &woken);
    if (woken) portYIELD_FROM_ISR();
  }
}

void limitTask(void *pvParameters) {
  int index;
  while (true) {
    if (xQueueReceive(limitQueue, &index, portMAX_DELAY) == pdTRUE) {
      LimitSwitch &lswitch = switches[index];
      if (stepperStatus == StepperStatus::HOMING && lswitch.status)
        lswitch.stepper->forceStop();
      Serial.printf("limit switch: %i %i\n", index, lswitch.status);
    }
    vTaskDelay(1);
  }
}

void InitSteppers() {
  engine.init();
  stepper_AZ = InitStepper(S1_STEP, S1_DIR, S1_EN, 30, 1000000);
  stepper_EL = InitStepper(S2_STEP, S2_DIR, S2_EN, 10, 70000);
  switches[0].stepper = stepper_AZ;
  switches[1].stepper = stepper_EL;  
}

void InitInterrupts() {
  attachInterruptArg(LM1, LimitSwitchEvent, (void *)0, CHANGE);
  attachInterruptArg(LM2, LimitSwitchEvent, (void *)1, CHANGE);

  switches[0].status = !((bool)digitalRead(LM1));
  switches[1].status = !((bool)digitalRead(LM2));

  taskCreateTracked(limitTask, "limitTask", 2048, NULL, 10, NULL);
}

bool HomeAxis(LimitSwitch axis, int homingSpeed, int retractDist, int timeout) {
  if(!axis.status) {
    int64_t start = esp_timer_get_time(), duration;
    uint32_t speed = axis.stepper->getSpeedInUs();  
    axis.stepper->setSpeedInHz(homingSpeed);
    axis.stepper->move(retractDist, true);
    axis.stepper->runForward();

    while(axis.stepper->isRunning() && (duration = esp_timer_get_time() - start) < timeout)
      vTaskDelay(1);

    if(duration < timeout) {
      axis.stepper->move(retractDist, true);
      axis.stepper->setSpeedInUs(speed);
    }
    else {
      axis.stepper->forceStop();
      return false;
    }
  }

  return true;
}

void HomeAxis_AZ(void *pvParameters) {
  if(!HomeAxis(switches[0], 10000, AZ_MOD, 30e6))
    serialPrintln("Failed to home azimuth: Timeout");

  xSemaphoreGive(homingSemaphore);
  vTaskDelete(NULL);
}

void HomeAxis_EL(void *pvParameters) {
  if(!HomeAxis(switches[1], 2000, EL_MOD, 5e6))
    serialPrintln("Failed to home elevation: Timeout");

  xSemaphoreGive(homingSemaphore);
  vTaskDelete(NULL);
}

void Home(void *pvParameters) {
  if(stepperStatus == StepperStatus::HOMING || status == m_Status::CAL) {
    vTaskDelete(NULL);
    return;
  }

  stepperStatus = StepperStatus::HOMING;  
  homingSemaphore = xSemaphoreCreateCounting(2, 0);

  switches[0].status = !((bool)digitalRead(LM1));
  switches[1].status = !((bool)digitalRead(LM2));

  taskCreateTracked(HomeAxis_AZ, "HomeAxis_AZ", 4096, NULL, 1, NULL);
  taskCreateTracked(HomeAxis_EL, "HomeAxis_EL", 4096, NULL, 1, NULL);

  for(int i = 0; i < 2; i++)
    xSemaphoreTake(homingSemaphore, portMAX_DELAY);

  vTaskDelay(1);
  M_target[0] = 0; M_target[1] = 0;
  stepper_AZ->setCurrentPosition(0);
  stepper_EL->setCurrentPosition(0);

  stepperStatus = StepperStatus::IDLE;
  vSemaphoreDelete(homingSemaphore);
  vTaskDelete(NULL);
}

void PointTo(float az, float el) {
  if(stepperStatus == StepperStatus::HOMING || status == m_Status::CAL) return;

  M_target[0] = az;
  M_target[1] = el;
}

void MoveTo(float az, float el) {
  if(stepperStatus == StepperStatus::HOMING || status == m_Status::CAL) return;

  boundAZEL(az, el);

  az = fmodf(az, 360.0f);
  if (az < 0) az += 360.0f;

  const int32_t REV = (int32_t)lroundf(360.0f * AZ_MOD);
  int32_t pos    = stepper_AZ->getCurrentPosition();
  int32_t target = (int32_t)lroundf(az * AZ_MOD);

  int32_t delta = ((target - pos) % REV + REV) % REV;
  if (delta > REV / 2) delta -= REV;

  stepper_AZ->moveTo(pos + delta);
  stepper_EL->moveTo((int32_t)lroundf(el * -EL_MOD));
}

void Spin360() {
  int32_t pos = stepper_AZ->getCurrentPosition();
  stepper_AZ->moveTo(pos + 360 * AZ_MOD);
}

void Halt() {
  stepper_AZ->forceStop();
  stepper_EL->forceStop();
}

void SetMotorsEnabled(bool enabled) {
  if(enabled) {
    stepper_AZ->enableOutputs();
    stepper_EL->enableOutputs();
    stepperStatus = StepperStatus::IDLE;
  }
  else {
    stepper_AZ->disableOutputs();
    stepper_EL->disableOutputs();
    stepperStatus = StepperStatus::S_DISABLED;
  }
}

void SetHoldPosition(bool enabled) {
  M_hold = enabled;
}