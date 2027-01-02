package main

import (
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
)

type stagedPhoto struct {
	temporary string
	target    string
}

func (s *brokerSession) stagePhoto(path string) int {
	if s.file != nil || s.photo != nil {
		return exitSoftware
	}
	target, inside := findInsideFileRoots(resolve(path, s.cwd), s.cwd)
	if !inside {
		fmt.Fprintln(s.stderr, outsideFileRoots(path))
		return exitDenied
	}
	dir := filepath.Dir(target)
	if err := os.MkdirAll(dir, 0700); err != nil {
		return s.failOnFile(err)
	}
	file, err := os.CreateTemp(dir, ".photo-*.tmp")
	if err != nil {
		return s.failOnFile(err)
	}
	s.file = file
	s.photo = &stagedPhoto{temporary: file.Name(), target: target}
	return exitOK
}

func (s *brokerSession) discardPhoto() {
	if s.photo == nil {
		return
	}
	if s.file != nil {
		s.file.Close()
		s.file = nil
	}
	if err := os.Remove(s.photo.temporary); err != nil {
		fmt.Fprintln(s.stderr, "receptor: couldn't remove the temporary photo")
	}
	s.photo = nil
}

func (s *brokerSession) commitPhoto() int {
	if s.photo == nil || s.file != nil {
		return exitSoftware
	}
	if err := os.Rename(s.photo.temporary, s.photo.target); err != nil {
		return s.failOnFile(err)
	}
	s.photo = nil
	return s.confirmPhoto(framePhotoSaved)
}

func (s *brokerSession) confirmPhoto(kind string) int {
	if json.NewEncoder(s.conn).Encode(frame{T: kind}) != nil {
		return exitUnavail
	}
	return exitOK
}
