package main

import (
	"encoding/json"
	"flag"
	"os"
	"reflect"
	"slices"
	"sort"
	"testing"
)

type protocolCommand struct {
	Name      string          `json:"name"`
	Platforms []string        `json:"platforms"`
	RunsIn    string          `json:"runsIn"`
	Flags     map[string]bool `json:"flags"`
}

const (
	thisPlatform = "android"
	runsInShell  = "shell"
)

func listShellEntries(t *testing.T) map[string]protocolCommand {
	t.Helper()
	raw, err := os.ReadFile("../../../protocol/commands.json")
	if err != nil {
		t.Fatal(err)
	}
	var file struct {
		Commands []protocolCommand `json:"commands"`
	}
	if err := json.Unmarshal(raw, &file); err != nil {
		t.Fatal(err)
	}
	entries := map[string]protocolCommand{}
	for _, command := range file.Commands {
		if command.RunsIn == runsInShell && slices.Contains(command.Platforms, thisPlatform) {
			entries[command.Name] = command
		}
	}
	return entries
}

func listFlags(set *flag.FlagSet) map[string]bool {
	flags := map[string]bool{}
	set.VisitAll(func(f *flag.Flag) {
		boolFlag, isBool := f.Value.(interface{ IsBoolFlag() bool })
		flags[f.Name] = !(isBool && boolFlag.IsBoolFlag())
	})
	return flags
}

func TestTheShellRunsExactlyTheCommandsTheProtocolFileSaysRunInIt(t *testing.T) {
	var pinned, kept []string
	for name := range listShellEntries(t) {
		pinned = append(pinned, name)
	}
	for _, command := range localCommands {
		kept = append(kept, command.name)
	}
	sort.Strings(pinned)
	sort.Strings(kept)
	if !reflect.DeepEqual(pinned, kept) {
		t.Errorf("protocol file has %v, the shell runs %v", pinned, kept)
	}
}

func TestEachShellCommandAcceptsExactlyTheFlagsInTheProtocolFile(t *testing.T) {
	entries := listShellEntries(t)
	for _, command := range localCommands {
		entry, pinned := entries[command.name]
		if !pinned {
			continue
		}
		if kept := listFlags(command.buildFlags()); !reflect.DeepEqual(entry.Flags, kept) {
			t.Errorf("%s: protocol file has %v, the shell has %v", command.name, entry.Flags, kept)
		}
	}
}
