$ErrorActionPreference = 'Stop'
python "$PSScriptRoot\build-native.py" --target windows @args
if ($LASTEXITCODE -ne 0) {
    throw "Native build failed with exit code $LASTEXITCODE"
}
