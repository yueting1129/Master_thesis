package org.matsim.surrogate;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

final class Csv {
    static List<String[]> read(Path path) throws IOException {
        String s = Files.readString(path, StandardCharsets.UTF_8).replace("\ufeff", "");
        List<String[]> rows = new ArrayList<>(); List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder(); boolean quoted = false;
        for (int i=0;i<s.length();i++) {
            char c=s.charAt(i);
            if(c=='"') { if(quoted && i+1<s.length() && s.charAt(i+1)=='"') {field.append('"');i++;} else quoted=!quoted; }
            else if(!quoted && (c==',' || c=='\n' || c=='\r')) {
                row.add(field.toString().trim()); field.setLength(0);
                if(c!=',') { rows.add(row.toArray(String[]::new)); row.clear(); if(c=='\r' && i+1<s.length() && s.charAt(i+1)=='\n')i++; }
            } else field.append(c);
        }
        if(quoted) throw new IOException("Unclosed CSV quote: "+path);
        if(!row.isEmpty() || !field.isEmpty()){row.add(field.toString().trim());rows.add(row.toArray(String[]::new));}
        return rows;
    }
    static String at(String[] row,int i){return i<row.length?row[i]:"";}
    static void write(Path p, List<? extends List<?>> rows) throws IOException {
        try(var w=Files.newBufferedWriter(p,StandardCharsets.UTF_8)) {
            for(var row:rows) {for(int i=0;i<row.size();i++) {if(i>0)w.write(',');String v=String.valueOf(row.get(i));w.write('"');w.write(v.replace("\"","\"\""));w.write('"');}w.newLine();}
        }
    }
}
