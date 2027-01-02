#!/bin/bash
# Generate 100 sample patients and publish the format ZIPs and run metadata in ./samples/.
set -e

# Start with fresh exports and ZIPs so reruns cannot pick up files from an earlier run.
mkdir -p output
work_dir=$(mktemp -d output/samples.XXXXXXXX)
trap 'rm -rf "$work_dir"' EXIT

./run_synthea -p 100 \
  --exporter.baseDirectory="$work_dir" \
  --exporter.metadata.export=true \
  --exporter.ccda.export=true \
  --exporter.fhir.export=true \
  --exporter.fhir_stu3.export=true \
  --exporter.fhir_dstu2.export=true \
  --exporter.csv.export=true

metadata=("$work_dir"/metadata/*.json)
if [[ ${#metadata[@]} -ne 1 || ! -s ${metadata[0]} ]]; then
  echo "Expected one non-empty metadata file for the sample run" >&2
  exit 1
fi

mkdir "$work_dir/samples"
# Keep the shared metadata separate so every JSON file in a FHIR ZIP is still FHIR.
mv "${metadata[0]}" "$work_dir/samples/synthea_sample_data_metadata_latest.json"
for type in ccda fhir fhir_stu3 fhir_dstu2 csv
do
  zip -jr "$work_dir/samples/synthea_sample_data_${type}_latest.zip" "$work_dir/$type/"
done

mkdir -p samples
mv "$work_dir"/samples/* samples/
