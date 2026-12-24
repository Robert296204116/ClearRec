package org.clearrec;

import java.io.*;
import java.nio.file.*;

public class Render {
  public static void main(String[] args) throws Exception {
    if (args.length < 3) throw new IllegalArgumentException("model input.wav output-dir [--plain]");
    File dest = new File(args[2]);
    dest.mkdirs();
    String a = args.length > 3 ? "plain" : "standard", b = args.length > 3 ? "gtcrn" : "strong";
    Engine.Stats s =
        Engine.run(
            new File(args[1]),
            new File(dest, a + ".wav"),
            new File(dest, b + ".wav"),
            Files.readAllBytes(Paths.get(args[0])),
            p -> {},
            args.length > 3);
    System.out.println(s.report());
  }
}
