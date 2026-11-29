"""Independent, read-only UDF/ISO namespace and payload audit (pip install pycdlib).

Uses pycdlib rather than the application's reader; never extracts game files.
"""
import argparse
import hashlib
import json
from pathlib import Path
import pycdlib
from audit_next_iso import inventory


class DigestWriter:
    def __init__(self):
        self.digest = hashlib.sha256()
        self.size = 0

    def write(self, data):
        self.digest.update(data)
        self.size += len(data)
        return len(data)


def audit(path):
    iso = inventory(path, hash_files=True)
    image = pycdlib.PyCdlib()
    image.open(str(path))
    try:
        if not image.has_udf():
            raise ValueError('Missing UDF filesystem')
        files = {}
        for directory, _, names in image.walk(udf_path='/'):
            for name in names:
                key = directory.strip('/') + '/' + name if directory != '/' else name
                digest = DigestWriter()
                image.get_file_from_iso_fp(digest, udf_path='/' + key)
                files[key] = {'bytes': digest.size, 'sha256': digest.digest.hexdigest()}
        if files.keys() != iso['files'].keys():
            raise ValueError('UDF/ISO namespace mismatch')
        for key, entry in files.items():
            if any(entry[field] != iso['files'][key][field] for field in ('bytes', 'sha256')):
                raise ValueError(f'UDF/ISO content mismatch: {key}')
        return {'image': Path(path).name, 'image_bytes': iso['image_bytes'],
                'independent_reader': 'pycdlib', 'udf_files': len(files),
                'iso_files': iso['file_count'], 'all_payloads_match': True}
    finally:
        image.close()


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('image', type=Path)
    args = parser.parse_args()
    print(json.dumps(audit(args.image), indent=2))
