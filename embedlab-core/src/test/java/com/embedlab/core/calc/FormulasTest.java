package com.embedlab.core.calc;

import com.embedlab.core.Units;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Accuracy tests for the core formulas (Section 13.3). Expected values are hand-calculated. */
class FormulasTest {

    @Test void ledResistor() {
        // (5 − 2) / 20 mA = 150 Ω
        assertEquals(150.0, Formulas.ledResistor(5, 2, 0.020), 1e-9);
        // (3.3 − 2.0) / 10 mA = 130 Ω
        assertEquals(130.0, Formulas.ledResistor(3.3, 2.0, 0.010), 1e-9);
        assertThrows(IllegalArgumentException.class, () -> Formulas.ledResistor(1.5, 2.0, 0.01));
    }

    @Test void divider() {
        assertEquals(2.5, Formulas.dividerVout(5, 10e3, 10e3), 1e-12);
        // 5 V → 3.3 V with 1k top: R2 = 1k·3.3/1.7 = 1941 Ω
        assertEquals(1941.18, Formulas.dividerR2(5, 3.3, 1000), 0.01);
        assertEquals(3.3, Formulas.dividerVout(5, 1000, Formulas.dividerR2(5, 3.3, 1000)), 1e-9);
    }

    @Test void lm317() {
        // R1 = 240, R2 = 720 → 1.25·4 = 5.0 V (+ 50 µA·720 = 36 mV)
        assertEquals(5.0, Formulas.lm317Vout(240, 720, 0), 1e-12);
        assertEquals(5.036, Formulas.lm317Vout(240, 720), 1e-9);
        assertEquals(720.0, Formulas.lm317R2(240, 5.0), 1e-9);
        assertThrows(IllegalArgumentException.class, () -> Formulas.lm317R2(240, 1.0));
    }

    @Test void ripple() {
        // 100 mA, 50 Hz, 1000 µF full-wave → 0.1 / (2·50·1e-3) = 1.0 V
        assertEquals(1.0, Formulas.rippleFullWave(0.1, 50, 1000e-6), 1e-12);
        assertEquals(2.0, Formulas.rippleHalfWave(0.1, 50, 1000e-6), 1e-12);
        // 12 Vrms → 16.97 Vpk; bridge with 0.7 V diodes → 15.57 V
        assertEquals(16.97, Formulas.rmsToPeak(12), 0.01);
        assertEquals(15.57, Formulas.bridgePeak(Formulas.rmsToPeak(12), 0.7), 0.01);
    }

    @Test void regulators() {
        assertEquals(5.0, Formulas.linearRegulatorOut(9, 5, 2), 1e-12);
        assertEquals(4.0, Formulas.linearRegulatorOut(6, 5, 2), 1e-12); // in dropout
        assertEquals(0.4, Formulas.regulatorDissipation(9, 5, 0.1), 1e-12);
    }

    @Test void rc() {
        assertEquals(0.01, Formulas.rcTau(10e3, 1e-6), 1e-15);
        // after one τ the capacitor is at 63.2 %
        assertEquals(0.632, Formulas.rcCharge(1, 1, 1), 0.001);
        assertEquals(0.368, Formulas.rcDischarge(1, 1, 1), 0.001);
        // time to 50 % = τ·ln 2
        assertEquals(Math.log(2), Formulas.rcTimeToCharge(5, 2.5, 1), 1e-12);
    }

    @Test void mcs51TimerReload() {
        // Mode 1, 1 ms at 12 MHz → 1000 machine cycles → 65536 − 1000 = 64536 = 0xFC18
        assertEquals(0xFC18, Formulas.mcs51TimerReload(1, 1e-3, 12e6));
        // Mode 1, 50 ms at 12 MHz → 50000 → 15536 = 0x3CB0
        assertEquals(0x3CB0, Formulas.mcs51TimerReload(1, 50e-3, 12e6));
        // Mode 2, 100 µs at 12 MHz → 100 → 156 = 0x9C
        assertEquals(0x9C, Formulas.mcs51TimerReload(2, 100e-6, 12e6));
        assertEquals(1e-6, Formulas.mcs51MachineCycle(12e6), 1e-15);
        assertThrows(IllegalArgumentException.class, () -> Formulas.mcs51TimerReload(1, 0.1, 12e6));
    }

    @Test void mcs51Baud() {
        // 11.0592 MHz, 9600 baud, SMOD = 0 → TH1 = 0xFD
        assertEquals(0xFD, Formulas.mcs51Th1ForBaud(11.0592e6, 9600, false));
        assertEquals(0xFA, Formulas.mcs51Th1ForBaud(11.0592e6, 4800, false));
        assertEquals(0xFD, Formulas.mcs51Th1ForBaud(11.0592e6, 19200, true));
        assertEquals(9600.0, Formulas.mcs51BaudFromTh1(11.0592e6, 0xFD, false), 1e-6);
    }

    @Test void avrUbrr() {
        // 16 MHz, 9600 → 103.17 → 103; actual 9615.38 → +0.16 %
        assertEquals(103, Formulas.avrUbrr(16e6, 9600));
        assertEquals(9615.38, Formulas.avrBaudFromUbrr(16e6, 103), 0.01);
        assertEquals(0.16, Formulas.baudErrorPercent(Formulas.avrBaudFromUbrr(16e6, 103), 9600), 0.01);
        // 16 MHz, 115200 → 7.68 → 8 → 111111 baud, −3.55 %
        assertEquals(8, Formulas.avrUbrr(16e6, 115200));
        assertEquals(-3.55, Formulas.baudErrorPercent(Formulas.avrBaudFromUbrr(16e6, 8), 115200), 0.01);
    }

    @Test void uartFrame() {
        assertEquals(10, Formulas.uartFrameBits(8, false, 1)); // 8N1
        assertEquals(12, Formulas.uartFrameBits(8, true, 2));  // 8E2
    }

    @Test void timerAndPwm() {
        // 16 MHz, PSC 15, ARR 999 → 1 MHz tick, 1 ms period, 1 kHz PWM
        assertEquals(1e-3, Formulas.timerPeriod(16e6, 15, 999), 1e-15);
        assertEquals(1000.0, Formulas.pwmFrequency(16e6, 15, 999), 1e-9);
        assertEquals(0.25, Formulas.pwmDuty(250, 999), 1e-12);
        assertEquals(1.0, Formulas.pwmDuty(5000, 999), 1e-12);
        int[] pa = Formulas.timerPscArr(16e6, 1e-3);
        assertEquals(1e-3, Formulas.timerPeriod(16e6, pa[0], pa[1]), 1e-9);
        assertTrue(pa[1] <= 0xFFFF);
    }

    @Test void adc() {
        // 10-bit at 5 V → 4.8828 mV; 12-bit at 3.3 V → 0.8057 mV
        assertEquals(4.8828e-3, Formulas.adcLsb(5, 10), 1e-7);
        assertEquals(0.8057e-3, Formulas.adcLsb(3.3, 12), 1e-7);
        assertEquals(512, Formulas.adcCode(2.5, 5, 10));
        assertEquals(1023, Formulas.adcCode(5.0, 5, 10));
        assertEquals(0, Formulas.adcCode(-0.2, 5, 10));
        assertEquals(2048, Formulas.adcCode(1.65, 3.3, 12));
    }

    @Test void sensors() {
        assertEquals(0.25, Formulas.lm35Voltage(25), 1e-12);   // 10 mV/°C
        assertEquals(80.0, Formulas.lm35Temp(0.80), 1e-9);
        // 1 cm → 2·0.01/343 = 58.31 µs
        assertEquals(58.31e-6, Formulas.ultrasonicEchoTime(0.01), 0.01e-6);
        assertEquals(0.35, Formulas.ultrasonicDistance(Formulas.ultrasonicEchoTime(0.35)), 1e-12);
        // NTC 10k, β = 3950 at 25 °C: R(25) = 10k, R(50) ≈ 3.59k
        assertEquals(10_000, Formulas.ntcResistance(10e3, 3950, 25, 25), 1e-6);
        assertEquals(3588, Formulas.ntcResistance(10e3, 3950, 25, 50), 5);
        assertEquals(50.0, Formulas.ntcTemperature(10e3, 3950, 25, Formulas.ntcResistance(10e3, 3950, 25, 50)), 1e-9);
        assertEquals(10e3, Formulas.ldrResistance(10e3, 0.7, 10), 1e-9);
        assertTrue(Formulas.ldrResistance(10e3, 0.7, 1000) < 1e3);
    }

    @Test void servo() {
        assertEquals(1.0e-3, Formulas.servoPulse(0), 1e-12);
        assertEquals(1.5e-3, Formulas.servoPulse(90), 1e-12);
        assertEquals(2.0e-3, Formulas.servoPulse(180), 1e-12);
        assertEquals(90.0, Formulas.servoAngle(1.5e-3), 1e-9);
        assertEquals(180.0, Formulas.servoAngle(2.5e-3), 1e-9);
    }

    @Test void crystalAndBattery() {
        // 22 pF + 22 pF with 5 pF stray → 16 pF
        assertEquals(16e-12, Formulas.crystalLoadCap(22e-12, 22e-12, 5e-12), 1e-18);
        assertEquals(22e-12, Formulas.crystalCapsFor(16e-12, 5e-12), 1e-18);
        assertEquals(20.0, Formulas.batteryLifeHours(2000, 100, 1.0), 1e-12);
        assertEquals(16.0, Formulas.batteryLifeHours(2000, 100, 0.8), 1e-12);
    }

    @Test void transistorAndMotor() {
        // 5 V drive, 0.7 V VBE, 100 mA, forced β 10 → (4.3)/(0.01) = 430 Ω
        assertEquals(430.0, Formulas.baseResistor(5, 0.7, 0.1, 10), 1e-9);
        assertEquals(3000.0, Formulas.motorRpm(3, 6, 6000), 1e-9);
    }

    @Test void rms() {
        assertEquals(1.0, Formulas.rmsBound(1), 1e-12);
        assertEquals(0.8284, Formulas.rmsBound(2), 1e-4);
        assertEquals(0.7798, Formulas.rmsBound(3), 1e-4);
        assertEquals(0.75, Formulas.utilisation(new double[]{1, 1}, new double[]{2, 4}), 1e-12);
    }

    @Test void timer555() {
        // R1 = 1 k, R2 = 10 k, C = 10 µF: f = 1.4427 / (21 k × 10 µF) = 6.87 Hz, duty = 11/21 = 52.4 %
        assertEquals(6.870, Formulas.astable555Frequency(1e3, 10e3, 10e-6), 0.001);
        assertEquals(11.0 / 21.0, Formulas.astable555Duty(1e3, 10e3), 1e-12);
        double f = Formulas.astable555Frequency(1e3, 10e3, 10e-6);
        assertEquals(1 / f, Formulas.astable555High(1e3, 10e3, 10e-6) + Formulas.astable555Low(10e3, 10e-6), 1e-12);
        assertEquals(0.11, Formulas.monostable555(10e3, 10e-6), 1e-12);
    }

    @Test void vmcuUart() {
        assertEquals(103, Formulas.vmcuUartDivisor(16e6, 9600));
        assertEquals(9615.38, Formulas.vmcuBaud(16e6, 103), 0.01);
        assertEquals(0.16, Formulas.baudErrorPercent(Formulas.vmcuBaud(16e6, 103), 9600), 0.01);
        assertEquals(8, Formulas.vmcuUartDivisor(16e6, 115200));
    }

    @Test void standardValues() {
        assertEquals(130, Formulas.standardAtLeast(130, 24), 1e-9);
        assertEquals(150, Formulas.standardAtLeast(130, 12), 1e-9);
        assertEquals(220, Formulas.nearestStandard(210, 12), 1e-9);
        assertEquals(4700, Formulas.nearestStandard(4600, 24), 1e-9);
        assertEquals(1000, Formulas.standardAtLeast(910.5, 24), 1e-9);
        assertEquals(0.47, Formulas.nearestStandard(0.5, 12), 1e-9);
    }

    @Test void colorCode() {
        var d = ResistorColorCode.decode(List.of(ResistorColorCode.Band.YELLOW, ResistorColorCode.Band.VIOLET),
                ResistorColorCode.Band.RED, ResistorColorCode.Band.GOLD);
        assertEquals(4700, d.ohms(), 1e-9);
        assertEquals(5.0, d.tolerancePercent());
        assertEquals(List.of(ResistorColorCode.Band.BROWN, ResistorColorCode.Band.BLACK, ResistorColorCode.Band.ORANGE),
                ResistorColorCode.encode(10_000, 2));
        // 5-band 4.7 kΩ: yellow-violet-black-brown
        assertEquals(List.of(ResistorColorCode.Band.YELLOW, ResistorColorCode.Band.VIOLET, ResistorColorCode.Band.BLACK,
                ResistorColorCode.Band.BROWN), ResistorColorCode.encode(4700, 3));
        // 4.7 Ω: yellow-violet-gold
        assertEquals(List.of(ResistorColorCode.Band.YELLOW, ResistorColorCode.Band.VIOLET, ResistorColorCode.Band.GOLD),
                ResistorColorCode.encode(4.7, 2));
    }

    @Test void units() {
        assertEquals(4700, Units.parse("4.7k"), 1e-9);
        assertEquals(4700, Units.parse("4k7"), 1e-9);
        assertEquals(100e-9, Units.parse("100nF"), 1e-18);
        assertEquals(2.2e6, Units.parse("2M2"), 1e-6);
        assertEquals(470, Units.parse("470Ω"), 1e-9);
        assertEquals(10e-6, Units.parse("10u"), 1e-15);
        assertEquals("4.7 kΩ", Units.format(4700, "Ω"));
        assertEquals("100 nF", Units.format(100e-9, "F"));
        assertThrows(NumberFormatException.class, () -> Units.parse("abc"));
    }
}
