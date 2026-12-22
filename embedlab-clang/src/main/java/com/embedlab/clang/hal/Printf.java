package com.embedlab.clang.hal;

import com.embedlab.clang.ast.CType;
import com.embedlab.clang.interp.RuntimeFault;
import com.embedlab.clang.rt.Runtime;
import com.embedlab.clang.rt.Val;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** printf-style formatting and Arduino-style print() for the C runtime. */
public final class Printf {
    private Printf() {}

    /** Format {@code fmt} with arguments args[start..]. Supports %d %i %u %x %X %o %c %s %f %e %g %p %% with flags, width, precision, h/l/ll. */
    public static String format(Runtime rt, String fmt, Val[] args, int start) {
        StringBuilder out = new StringBuilder();
        int ai = start;
        for (int i = 0; i < fmt.length(); i++) {
            char c = fmt.charAt(i);
            if (c != '%') { out.append(c); continue; }
            if (i + 1 < fmt.length() && fmt.charAt(i + 1) == '%') { out.append('%'); i++; continue; }
            int j = i + 1;
            StringBuilder spec = new StringBuilder("%");
            while (j < fmt.length() && "-+ 0#".indexOf(fmt.charAt(j)) >= 0) spec.append(fmt.charAt(j++));
            while (j < fmt.length() && Character.isDigit(fmt.charAt(j))) spec.append(fmt.charAt(j++));
            if (j < fmt.length() && fmt.charAt(j) == '.') { spec.append('.'); j++; while (j < fmt.length() && Character.isDigit(fmt.charAt(j))) spec.append(fmt.charAt(j++)); }
            while (j < fmt.length() && "hlLzjt".indexOf(fmt.charAt(j)) >= 0) j++;
            if (j >= fmt.length()) { out.append(fmt.substring(i)); break; }
            char conv = fmt.charAt(j);
            i = j;
            if (ai >= args.length) throw new RuntimeFault(null, 0, "printf: the format uses more % conversions than arguments given.",
                    "Each %d, %s, %f ... needs a matching argument.");
            Val v = args[ai++];
            String s = spec.toString();
            switch (conv) {
                case 'd', 'i' -> out.append(String.format(Locale.ROOT, s + "d", v.asLong()));
                case 'u' -> out.append(String.format(Locale.ROOT, s + "s", Long.toUnsignedString(unsignedOf(v))));
                case 'x', 'X', 'o' -> out.append(String.format(Locale.ROOT, s + conv, unsignedOf(v)));
                case 'c' -> out.append(String.format(Locale.ROOT, s + "c", (char) (v.asLong() & 0xFF)));
                case 's' -> out.append(String.format(Locale.ROOT, s + "s", rt.readString(v.i)));
                case 'f', 'F' -> out.append(fixed(s, v.asDouble()));
                case 'e', 'E', 'g', 'G' -> out.append(String.format(Locale.ROOT, s + conv, v.asDouble()));
                case 'p' -> out.append(String.format("0x%08X", v.i & 0xFFFF_FFFFL));
                default -> throw new RuntimeFault(null, 0, "printf: unsupported conversion %" + conv + ".", "Use %d, %u, %x, %c, %s or %f.");
            }
        }
        return out.toString();
    }

    /**
     * %f exactly like C: the exact binary value of the double is rounded half-to-even (Java's String.format rounds the
     * shortest decimal string half-up, which differs for values such as 0.125 or 2.675).
     */
    static String fixed(String spec, double d) {
        if (Double.isNaN(d)) return pad(spec, "nan");
        if (Double.isInfinite(d)) return pad(spec, d > 0 ? (spec.contains("+") ? "+inf" : "inf") : "-inf");
        int dot = spec.indexOf('.');
        int prec = 6;
        if (dot >= 0) prec = dot + 1 < spec.length() ? Integer.parseInt(spec.substring(dot + 1)) : 0;
        String digits = new BigDecimal(d).setScale(prec, RoundingMode.HALF_EVEN).abs().toPlainString();
        if (prec == 0 && spec.contains("#")) digits += ".";
        boolean neg = d < 0 || (d == 0 && 1 / d < 0);
        String sign = neg ? "-" : spec.contains("+") ? "+" : spec.contains(" ") ? " " : "";
        String flags = spec.substring(1, dot >= 0 ? dot : spec.length());
        int width = 0;
        String w = flags.replaceAll("^[-+ 0#]*", "");
        if (!w.isEmpty()) width = Integer.parseInt(w);
        boolean left = flags.startsWith("-") || flags.matches("^[+ 0#]*-.*");
        boolean zero = !left && flags.replaceAll("[1-9].*$", "").contains("0");
        StringBuilder sb = new StringBuilder();
        int len = sign.length() + digits.length();
        if (len >= width) return sign + digits;
        if (left) return sb.append(sign).append(digits).append(" ".repeat(width - len)).toString();
        if (zero) return sb.append(sign).append("0".repeat(width - len)).append(digits).toString();
        return sb.append(" ".repeat(width - len)).append(sign).append(digits).toString();
    }

    private static String pad(String spec, String text) {
        String w = spec.substring(1).replaceAll("[.].*$", "").replaceAll("^[-+ 0#]*", "");
        int width = w.isEmpty() ? 0 : Integer.parseInt(w);
        return text.length() >= width ? text : (spec.contains("-") ? text + " ".repeat(width - text.length()) : " ".repeat(width - text.length()) + text);
    }

    private static long unsignedOf(Val v) {
        if (v.type instanceof CType.Int it && it.bytes < 8) return v.i & ((1L << (it.bytes * 8)) - 1);
        if (v.type.isPointer()) return v.i & 0xFFFF_FFFFL;
        return v.asLong();
    }

    /** Arduino print(value[, base | digits]). */
    public static String printValue(Runtime rt, Val[] a) {
        Val v = a[0];
        long fmt = a.length > 1 ? a[1].asLong() : -1;
        if (v.type.isFloat()) {
            int digits = fmt >= 0 ? (int) Math.min(fmt, 10) : 2;
            if (Double.isNaN(v.d)) return "nan";
            if (Double.isInfinite(v.d)) return "inf";
            return new BigDecimal(v.d).setScale(digits, RoundingMode.HALF_UP).toPlainString();
        }
        if (v.type instanceof CType.Ptr p && p.target == CType.CHAR) return rt.readString(v.i);
        if (v.type == CType.CHAR && fmt < 0) return String.valueOf((char) (v.i & 0xFF));
        long x = v.i;
        if (fmt == 16) return Long.toHexString(unsignedOf(v)).toUpperCase(Locale.ROOT);
        if (fmt == 2) return Long.toBinaryString(unsignedOf(v));
        if (fmt == 8) return Long.toOctalString(unsignedOf(v));
        if (v.type instanceof CType.Int it && !it.signed) return Long.toUnsignedString(unsignedOf(v));
        return String.valueOf(x);
    }
}
