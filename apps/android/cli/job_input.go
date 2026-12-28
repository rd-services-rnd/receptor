package main

import (
	"flag"
	"io"
)

type jobInput struct {
	asJSON         bool
	timeoutSeconds int
	tailLines      int
	ids            []string
}

type jobFlags struct {
	set     *flag.FlagSet
	asJSON  *bool
	timeout *int
	tail    *int
}

func buildJobFlags(sub string, stderr io.Writer) jobFlags {
	fs := flag.NewFlagSet("receptor job "+sub, flag.ContinueOnError)
	fs.SetOutput(stderr)
	return jobFlags{
		set:     fs,
		asJSON:  fs.Bool("json", false, "JSON Lines output"),
		timeout: fs.Int("timeout", 600, "wait: seconds to wait"),
		tail:    fs.Int("tail", 100, "log/wait: last N lines (0 for all)"),
	}
}

func parseJobInput(sub string, args []string, stderr io.Writer) (jobInput, error) {
	flags := buildJobFlags(sub, stderr)
	if err := flags.set.Parse(flagsBeforePositionals(args)); err != nil {
		return jobInput{}, err
	}
	return jobInput{asJSON: *flags.asJSON, timeoutSeconds: *flags.timeout, tailLines: *flags.tail, ids: flags.set.Args()}, nil
}
