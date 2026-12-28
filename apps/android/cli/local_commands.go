package main

import (
	"flag"
	"io"
)

type localCommand struct {
	name       string
	run        func(args []string, stdout, stderr io.Writer) int
	buildFlags func() *flag.FlagSet
}

var localCommands = []localCommand{
	{"job list", runJob("list"), buildJobFlagSet},
	{"job wait", runJob("wait"), buildJobFlagSet},
	{"job log", runJob("log"), buildJobFlagSet},
	{"job kill", runJob("kill"), buildJobFlagSet},
	{"files hash", hashCommand, buildNoFlags},
}

func runJob(sub string) func(args []string, stdout, stderr io.Writer) int {
	return func(args []string, stdout, stderr io.Writer) int { return jobCommand(sub, args, stdout, stderr) }
}

func buildJobFlagSet() *flag.FlagSet { return buildJobFlags("", io.Discard).set }

func buildNoFlags() *flag.FlagSet { return flag.NewFlagSet("", flag.ContinueOnError) }

func findLocalCommand(args []string) (localCommand, bool) {
	if len(args) < 2 {
		return localCommand{}, false
	}
	name := args[0] + " " + args[1]
	for _, command := range localCommands {
		if command.name == name {
			return command, true
		}
	}
	return localCommand{}, false
}
