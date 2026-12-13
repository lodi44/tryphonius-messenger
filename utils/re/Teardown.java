// Ghidra headless script: factual teardown dump for a stripped ELF.
// Prints program identity, memory layout with permissions, the external
// library/import surface, function counts, and string hits for the regexes
// passed as script arguments.
import ghidra.app.script.GhidraScript;
import ghidra.program.model.listing.Data;
import ghidra.program.model.listing.DataIterator;
import ghidra.program.model.mem.MemoryBlock;
import ghidra.program.model.symbol.Symbol;
import ghidra.program.model.symbol.SymbolIterator;
import ghidra.program.model.symbol.SymbolType;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Teardown extends GhidraScript {

    @Override
    public void run() throws Exception {
        println("== PROGRAM ==");
        println("name: " + currentProgram.getName());
        println("executable format: " + currentProgram.getExecutableFormat());
        println("language: " + currentProgram.getLanguageID());
        println("compiler spec: " + currentProgram.getCompilerSpec().getCompilerSpecID());
        println("image base: " + currentProgram.getImageBase());
        println("sha256: " + currentProgram.getExecutableSHA256());
        println("functions: " + currentProgram.getFunctionManager().getFunctionCount());

        println("");
        println("== MEMORY BLOCKS ==");
        for (MemoryBlock b : currentProgram.getMemory().getBlocks()) {
            println(String.format("%-18s %s  size=0x%x  %s%s%s  init=%s",
                b.getName(), b.getStart() + "-" + b.getEnd(), b.getSize(),
                b.isRead() ? "r" : "-", b.isWrite() ? "w" : "-",
                b.isExecute() ? "x" : "-", b.isInitialized()));
        }

        println("");
        println("== EXTERNAL LIBRARIES ==");
        for (String lib : currentProgram.getExternalManager().getExternalLibraryNames()) {
            println(lib);
        }

        println("");
        println("== IMPORTS ==");
        List<String> imports = new ArrayList<>();
        SymbolIterator it = currentProgram.getSymbolTable().getExternalSymbols();
        while (it.hasNext() && !monitor.isCancelled()) {
            Symbol s = it.next();
            if (s.getSymbolType() == SymbolType.FUNCTION) imports.add(s.getName());
        }
        imports.sort(String::compareTo);
        println("import count: " + imports.size());
        println(String.join(" ", imports));

        String[] args = getScriptArgs();
        if (args.length == 0) return;

        Pattern[] patterns = new Pattern[args.length];
        int[] hits = new int[args.length];
        for (int i = 0; i < args.length; i++) patterns[i] = Pattern.compile(args[i]);

        println("");
        println("== STRING HITS ==");
        DataIterator di = currentProgram.getListing().getDefinedData(true);
        while (di.hasNext() && !monitor.isCancelled()) {
            Data d = di.next();
            Object v = d.getValue();
            if (!(v instanceof String)) continue;
            String s = (String) v;
            for (int i = 0; i < patterns.length; i++) {
                if (patterns[i].matcher(s).find()) {
                    if (hits[i] < 40) {
                        println("[" + args[i] + "] " + d.getAddress() + "  " +
                            s.replace('\n', ' ').replace('\r', ' '));
                    }
                    hits[i]++;
                }
            }
        }
        println("");
        println("== HIT TOTALS ==");
        for (int i = 0; i < args.length; i++) {
            println(args[i] + " -> " + hits[i]);
        }
    }
}
