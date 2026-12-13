## Cardputer[Get one now!![Thumbnail](https://docs.m5stack.com/assets/shop-link.svg)](https://shop.m5stack.com/products/m5stack-cardputer-kit-w-m5stamps3)

SKU:K132

## Description

**Cardputer** is a card-sized computer designed for engineers, featuring a Stamp-S3 as the main controller. For human-machine interaction, it is equipped with a 56-key keyboard and a 1.14-inch TFT screen. The onboard SPM1423 digital MEMS microphone supports recording or wake-up functions, while the built-in cavity speaker enables audio playback. An infrared emitter provides IR control capability. Expansion is provided via a Grove port for custom sensor connection, and a microSD card slot allows storage expansion. Power is supplied by an internal 120 mAh battery plus a 1400 mAh battery in the base, greatly extending battery life. Integrated charge, boost and buck circuits are included. The magnetic base can attach to metal surfaces and offers LEGO-compatible mounting holes. Cardputer is ideal for rapid functional prototyping, industrial control, smart-home systems and more.

## Note

Disassembly Notice

When removing the StampS3 module from the front panel, be very careful with the FPC cable and connector on the back. Gently pull it out to avoid damaging the screen connector. Refer to the operation video in the [Cardputer Accessory Kit](https://docs.m5stack.com/en/accessory/Cardputer_Accessory_Kit).

## Tutorial

This tutorial shows you how to program and control the Cardputer using the Arduino IDE.

This tutorial shows you how to control the Cardputer using the UiFlow2 graphical programming platform.

## Features

-   Stamp-S3 microcontroller
-   56-key keyboard
-   1.14-inch TFT screen
-   Cavity speaker and SPM1423 digital MEMS microphone
-   Infrared emitter for IR control
-   HY2.0-4P port for connecting and expanding I2C sensors
-   microSD card slot for storage expansion
-   Built-in 120 mAh battery plus 1400 mAh battery in the base for long battery life
-   Magnetic base with LEGO-compatible mounting holes
-   Development Platform
    -   UiFlow2
    -   Arduino IDE
    -   ESP-IDF
    -   PlatformIO

## Includes

-   1 x Cardputer
-   1 x Hex Key L-Shape 2.0mm (For M2 Screw)

## Applications

-   Rapid functional verification and prototyping
-   Industrial control and automation
-   Smart-home control systems
-   Data acquisition and sensor monitoring
-   Embedded system development and education
-   Wireless communication and IoT projects

## Specifications

| Specification | Parameter |
|----------------------|------------------------------------------------------------------------------|
| SoC | ESP32-S3FN8 @ Xtensa® 32-bit LX7 dual-core processor, clock frequency 240MHz |
| USB | USB OTG, USB Serial/JTAG |
| Flash | 8MB |
| Wi-Fi | 2.4 GHz Wi-Fi |
| Storage | SD Card |
| Keyboard | 56 keys (4 x 14) |
| Buttons | 1 x Reset button + 1 x User button |
| Grove | 1 x HY2.0-4P |
| Battery Capacity | 120 mAh + 1400 mAh (in base) |
| Screen | ST7789V2 @ 1.14 inch, 240 x 135 px |
| Speaker | 1W @ 8Ω I2S @ NS4168 |
| Microphone | MEMS microphone @ SPM1423 |
| IR Emitting Distance | 410 cm at ∠0°, 170 cm at ∠45°, 66 cm at ∠90° |
| Sleep Current | DC 4.2 V @ 0.26 µA |
| Working Current | IR mode: DC 4.2 V @ 255.6 mA; Keyboard mode: DC 4.2 V @ 165.7 mA |
| Product Size | 84.0 x 54.0 x 19.7 mm |
| Product Weight | 92.3 g |
| Package Size | 145.7 x 95.0 x 20.7 mm |
| Gross Weight | 109.9 g |

## Learn

### Download Mode

Set the side power switch on the Cardputer to the `OFF` position. Before powering on, press and hold the G0 button while connecting the device to a computer via a USB Type-C data cable. Release the button after the device is powered on; the device enters download mode.

![schematics](https://m5stack.oss-cn-shenzhen.aliyuncs.com/resource/docs/products/core/Cardputer/cardputer%20(2).gif)

### Charging Notes

When charging the Cardputer, please switch the power to `ON`.

![](https://m5stack-doc.oss-cn-shenzhen.aliyuncs.com/481/K132-01.jpg)

## Schematics

-   [Cardputer Schematics PDF](https://m5stack-doc.oss-cn-shenzhen.aliyuncs.com/481/Sch_M5Cardputer.pdf)
-   [Cardputer Base Schematics PDF](https://m5stack-doc.oss-cn-shenzhen.aliyuncs.com/481/Sch_M5cardputer_Base.pdf)
-   [Stamp-S3 Schematics PDF](https://m5stack-doc.oss-cn-shenzhen.aliyuncs.com/522/Sch_M5StampS3_v0.2.pdf)

## PinMap

### SPM1423 MIC

| ESP32-S3FN8 | G46 | G43 | 3.3V | GND |
|-------------|-----|-----|------|-----|
| SPM1423 | DAT | CLK | VCC | GND |

### microSD Socket

| ESP32-S3FN8 | G12 | G14 | G40 | G39 |
|----------------|-----|------|-----|------|
| microSD Socket | CS | MOSI | CLK | MISO |

### ST7789V2 & RGB LED

| ESP32-S3FN8 | G38 | G33 | G34 | G35 | G36 | G37 |
|-------------|---------|-----|-----|-----|-----|-----|
| ST7789V2 | DISP_BL | RST | RS | DAT | SCK | CS |
| RGB LED | VDD |  |  |  |  |  |

### Keyboard & Battery Detect

| ESP32-S3FN8 | G10 | G7/G6/G5/G4/G3/G15/G13 | G11/G9/G8 |
|----------------------|-----|------------------------|-----------|
| Battery Detect (ADC) | ADC |  |  |
| 74HC138 |  | Y7~Y0 | A2/A1/A0 |

### Speaker & IR

| ESP32-S3FN8 | G41 | G42 | G43 | G44 |
|------------------|------|-------|-------|-----|
| NS4168 (Speaker) | BCLK | SDATA | LRCLK |  |
| IR |  |  |  | TX |

### HY2.0-4P

| HY2.0-4P | Black | Red | Yellow | White |
|-------------|-------|-----|--------|-------|
| PORT.CUSTOM | GND | 5V | G2 | G1 |

## Model Size

![module size](https://static-cdn.m5stack.com/resource/docs/products/core/Cardputer/img-401ac270-d997-4164-ae79-d28be7a3dfaf.png)

## Structure

-   [Cardputer Structure Files](https://github.com/m5stack/M5_Hardware/tree/master/Products/K132_Cardputer/Structures)

## Datasheets

-   [SPM1423](https://m5stack.oss-cn-shenzhen.aliyuncs.com/resource/docs/datasheet/core/SPM1423HM4H-B_datasheet_en.pdf)
-   [NS4168](https://m5stack.oss-cn-shenzhen.aliyuncs.com/resource/docs/datasheet/core/NS4168_CN_datasheet.pdf)
-   [ST7789V2](https://m5stack.oss-cn-shenzhen.aliyuncs.com/resource/docs/datasheet/unit/lcd/ST7789V2_SPEC_V1.0.pdf)

## Softwares

### Arduino

-   [Cardputer Arduino Quick Start](https://docs.m5stack.com/en/arduino/m5cardputer/program)
-   [Cardputer Arduino Library](https://github.com/m5stack/M5Cardputer)

### UiFlow2

-   [Cardputer UiFlow2 Quick Start](https://docs.m5stack.com/en/uiflow2/cardputer/program)
-   [Cardputer UiFlow2 Docs](https://uiflow-micropython.readthedocs.io/en/latest/controllers/cardputer.html)

### PlatformIO

```makefile
[env:m5stack-cardputer]
platform = espressif32@6.7.0
board = esp32-s3-devkitc-1
framework = arduino
upload_speed = 1500000
build_flags =
    -DESP32S3
    -DCORE_DEBUG_LEVEL=5
    -DARDUINO_USB_CDC_ON_BOOT=1
          -DARDUINO_USB_MODE=1

lib_deps =
    M5Cardputer=https://github.com/m5stack/M5Cardputer
```

### ESP-IDF

-   [Cardputer Factory Firmware](https://github.com/m5stack/M5Cardputer-UserDemo)

### Easyloader

| Easyloader | Download | Note |
|--------------------------------|----------|------|
| Cardputer User Demo Easyloader | [download](https://m5stack.oss-cn-shenzhen.aliyuncs.com/resource/docs/products/core/Cardputer/Cardputer.exe) | / |

## Video

Cardputer Introduction

YouTube unavailable? Switch to Chinese · Bilibili

Video list 2

Cardputer Introduction MP4 2 Cardputer Video 2 EN Chinese

## Product Comparison

To compare information on the Cardputer series products, you can visit the [Product Selection Table](https://docs.m5stack.com/en/products_selector/m5cardputer_compare?select=K132), check the target products, and get the comparison results. The selection table covers key information such as core parameters and functional features, and supports comparison of multiple products simultaneously.

## FAQ

Q1 How to enable the PSRAM of Cardputer?

Cardputer does not have a PSRAM, so you are not able to enable it.

Q2 What is the maximum supported capacity of the SD card, and why is there no response when the SD card is inserted?

Theoretically, devices based on ESP32 support up to 16G. We recommend using a SD card model SDSQUNC-016G-ZN6MA.

Q3 How to implement OTA for wireless code upload?

Step 1: Select the corresponding host development board and port. Step 2: Open the BasicOTA code, modify the WiFi name and password, and after uploading, a new port will appear. Step 3: Disconnect the host from the computer, ensure the computer and the host are on the same network as set in the code, power the host, select the virtual port, and you can wirelessly upload any program.

Q4 Why does Cardputer has 2 batteries?

The 120mAh battery is the main one, and the 1400mAh battery is used to extend the battery life. You can use the internal 120mAh battery even if you remove the back cover.

Q5 Why is my Cardputer's infrared function not responding to any device, and my phone's camera can't see the emitted light?

The inability to see light emitted by the IR sensor within the phone's camera does not necessarily mean that the IR sensor is not sending any signal; it could be related to many possibilities (such as the phone's camera blocking infrared signals). We suggest you first check if the IR element on the Cardputer is intact. If the IR element is in its correct position, it is likely functioning correctly. You can test it using any electronic device with infrared reception capabilities. We recommend using our provided example code: https://docs.m5stack.com/en/arduino/m5cardputer/ir\_nec

Q6 Unable to flash firmware/Unable to connect to computer.

Please follow these steps to see if they resolve the issue: ### 1. Check for Physical Damage Check the equipment for any obvious signs of physical damage. ### 2. Enter Download Mode Correctly put the device into download mode: \[Download Mode Tutorial\](https://docs.m5stack.com/en/core/Cardputer-Adv#learn) \* In download mode, the device screen will go black. \* Connect the device using a USB cable and open \*\*Device Manager\*\*. \* Check if the Device Manager page refreshes after the device is plugged in, and if a new device appears in \*\*Universal Serial Bus controllers\*\*. \*\*If the device is not recognized:\*\* 1. If you are using USB Type-C to Type-C, try switching to \*\*Type-A to Type-C\*\*. 2. Try replacing the USB cable, computer port, and computer with ones that can be used to transfer data. 3. \*\*Note:\*\* For Windows systems, please prioritize using Windows 10/11; Windows 7/8 may not recognize the device. ### 3. Flash Factory Firmware If your computer can recognize the device, please try flashing the factory firmware according to these tutorials: \* \*\*Cardputer-ADV:\*\* \[Restore Factory Tutorial\](https://docs.m5stack.com/en/guide/restore\_factory/cardputer\_adv) \* \*\*Cardputer / Cardputer V1.1:\*\* \[Restore Factory Tutorial\](https://docs.m5stack.com/en/guide/restore\_factory/cardputer) ### 4. Troubleshoot Flashing Failures If your computer recognizes the device but cannot flash the firmware (e.g., the recognition pop-up keeps appearing or flashing fails), please try: 1. Confirming the device has correctly entered download mode. 2. If the device is reliably recognized but flashing fails, erase the entire flash memory: Click \*\*Burn -> Erase\*\* in M5Burner, then try flashing the firmware normally. ### 5. Advanced Repair for StampS3/S3A (Proceed with Caution) If none of the above methods work, follow these steps to repair the internal StampS3/S3A: 1. Turn off the device power and connect the USB cable to the device. 2. Remove the StampS3/S3A from the Cardputer (Refer to the video starting at 0:15): \[Cardputer Accessory Kit Tutorial\](https://docs.m5stack.com/en/accessory/Cardputer\_Accessory\_Kit\_v1.1) 3. Put the StampS3/S3A into download mode individually: \* Unplug the USB cable. \* Press and hold the \*\*Boot button\*\* on the StampS3/S3A. \* Plug in the USB cable and then release the button. (\[StampS3 Operation\](https://docs.m5stack.com/en/core/StampS3#operation)) 4. In \*\*M5Burner\*\*, erase the flash for StampS3/S3A. 5. Try flashing the firmware again. If successful, reinstall it into the Cardputer.

Q7 IR function malfunction

1\. Flash the Userdemo firmware to Cardputer. 2. Prepare a mobile phone and a working infrared remote control. 3. Send a signal using the infrared remote control. Open your phone's camera and check if the remote control emits a purple light that is visible to the camera but invisible to the naked eye. If so, it means your phone's camera does not have an IR filter. 4. Enable the IR transmission function on the Cardputer Userdemo firmware and send any signal. Observe the signal using your phone's camera. If your phone's camera can see purple light emanating from the IR sensor, the infrared function is working properly; otherwise, the infrared function is generally faulty.

Q8 Battery malfunction/Unable to power on

\### 1. Flash the Firmware You can download the firmware from the link below: \*\*Firmware Link:\*\* \[Google Drive Download\](https://drive.google.com/drive/folders/1Kzm56LhxuDg-PGE00lmbHPByBFB0db3J?usp=sharing) \*\*Flashing Instructions:\*\* \* \*\*Windows:\*\* Directly run \`bat\_check\_adv.exe\` to flash the firmware. \* \*\*macOS / Linux:\*\* Use the \`esptool\` command: \`\`\`bash esptool write-flash 0x0 <PATH\_TO\_THE\_BIN\_FILE> \`\`\` ### 2. Battery & Voltage Testing Please test the following three scenarios and observe the voltage readings on the screen: 1. \*\*USB Plugged In + Switch ON:\*\* The voltage displayed on the screen is the battery voltage \*\*plus\*\* the voltage rise caused by the charging current \*\*minus\*\* the load voltage drop. 2. \*\*USB Plugged In + Switch OFF:\*\* The voltage displayed on the screen is the battery voltage \*\*plus\*\* the voltage rise caused by the charging current. \* \*Note: It is normal for the voltage and battery level to fluctuate in this state.\* 3. \*\*USB Unplugged + Switch ON:\*\* The screen will display the \*\*actual battery voltage\*\*. ### 3. Expected Observations \* Check if the voltage values displayed on the screen match the logic in the scenarios above. \* In \*\*Scenario 1\*\*, observe if the voltage and battery level slowly increase over time. \* \*\*Charging Time:\*\* Typically, the Cardputer ADV's battery requires \*\*6-7 hours\*\* to fully charge.

[View more FAQs →](https://faq.m5stack.com/)