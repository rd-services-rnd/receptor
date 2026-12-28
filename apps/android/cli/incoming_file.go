package main

import (
	"fmt"
	"io"
	"os"
	"path/filepath"
	"strings"
)

type incomingFile struct {
	root *os.Root
	file *os.File
	name string
}

func createIncomingFile(home, path string) (*incomingFile, error) {
	name, err := filepath.Rel(home, path)
	if err != nil || !filepath.IsAbs(home) || !filepath.IsLocal(name) {
		return nil, os.ErrPermission
	}
	root, err := os.OpenRoot(home)
	if err != nil {
		return nil, err
	}
	dir := ""
	for _, part := range strings.Split(filepath.Dir(name), string(filepath.Separator)) {
		dir = filepath.Join(dir, part)
		if err := root.Mkdir(dir, 0700); err != nil && !os.IsExist(err) {
			root.Close()
			return nil, err
		}
	}
	file, err := root.OpenFile(name, os.O_CREATE|os.O_EXCL|os.O_WRONLY, 0600)
	if err != nil {
		root.Close()
		return nil, err
	}
	return &incomingFile{root, file, name}, nil
}

func (f *incomingFile) discard(stderr io.Writer) {
	f.file.Close()
	if f.root.Remove(f.name) != nil {
		fmt.Fprintln(stderr, "receptor: couldn't remove the partial file")
	}
	f.root.Close()
}
