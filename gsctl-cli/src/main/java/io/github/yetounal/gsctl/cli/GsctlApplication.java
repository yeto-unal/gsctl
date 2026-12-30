package io.github.yetounal.gsctl.cli;

import picocli.CommandLine;
import picocli.CommandLine.Command;

@Command(
        name = "gsctl",
        version = "gsctl 0.1.0",
        mixinStandardHelpOptions = true,
        description = "Declarative GitOps, diff, drift detection, and sync CLI for GeoServer.",
        subcommands = {
                ValidateCommand.class,
                PlanCommand.class,
                ApplyCommand.class,
                ExportCommand.class,
                DriftCommand.class
        }
)
public class GsctlApplication implements Runnable {

    @Override
    public void run() {
        new CommandLine(this).usage(System.out);
    }

    public static void main(String[] args) {
        int exitCode = new CommandLine(new GsctlApplication()).execute(args);
        System.exit(exitCode);
    }
}
