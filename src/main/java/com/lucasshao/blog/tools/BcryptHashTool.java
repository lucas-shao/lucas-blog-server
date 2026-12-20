package com.lucasshao.blog.tools;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

public final class BcryptHashTool {

    private BcryptHashTool() {
    }

    public static void main(String[] args) {
        if (args.length != 1 || args[0].isBlank()) {
            System.err.println("Usage: BcryptHashTool <plain-password>");
            System.exit(1);
        }
        System.out.println(new BCryptPasswordEncoder().encode(args[0]));
    }
}
