#!/usr/bin/env python3
"""根据 Gradle 集中版本配置生成自有更新源的 update.json / update-beta.json / version.json。

版本号唯一权威来源是 gradle.properties 的 APP_VERSION_CODE / APP_VERSION_NAME；
TAG_NAME 必须与之对应（v1.0.0 <-> 1.0.0），避免 tag 与apk内版本号漂移。
"""
import os
import re
import json
import datetime
import subprocess

DEFAULT_REPO = "xjlverycool-maker/168"


def read_gradle_version(path: str) -> tuple[int, str]:
    """从 gradle.properties 读取 APP_VERSION_CODE 与 APP_VERSION_NAME。"""
    code, name = None, None
    if os.path.exists(path):
        with open(path, "r", encoding="utf-8") as f:
            for line in f:
                line = line.strip()
                if line.startswith("#") or "=" not in line:
                    continue
                key, value = line.split("=", 1)
                key, value = key.strip(), value.strip()
                if key == "APP_VERSION_CODE":
                    code = int(value)
                elif key == "APP_VERSION_NAME":
                    name = value
    if code is None or not name:
        raise RuntimeError(
            f"Missing APP_VERSION_CODE / APP_VERSION_NAME in {path}; "
            "version metadata cannot be generated."
        )
    return code, name


def main():
    tag = os.environ.get("TAG_NAME", "").strip()
    if tag.startswith("refs/tags/"):
        tag = tag.replace("refs/tags/", "", 1)

    repo = os.environ.get("GITHUB_REPOSITORY", DEFAULT_REPO)
    release_body = os.environ.get("RELEASE_BODY", "").strip()

    version_code, gradle_version_name = read_gradle_version("gradle.properties")

    # tag 与 gradle.properties 必须一致，防止发布tag忘了递增版本号
    tag_version = tag[1:] if tag.startswith("v") else tag
    if tag and tag_version != gradle_version_name:
        raise RuntimeError(
            f"Tag version mismatch: tag={tag} -> {tag_version}, "
            f"gradle.properties APP_VERSION_NAME={gradle_version_name}. "
            "Update gradle.properties before tagging."
        )
    version_name = tag_version or gradle_version_name

    changelog = release_body
    if not changelog:
        try:
            commit_msg = subprocess.check_output(
                ["git", "log", "-1", "--pretty=format:%s\n%b"],
                text=True
            ).strip()
            changelog = commit_msg if commit_msg else f"发布版本 {tag or version_name}"
        except Exception:
            changelog = f"发布版本 {tag or version_name}"

    # versionCode 是唯一升降判据；带后缀的 tag（v1.0.1-beta.1）只写 update-beta.json
    is_beta = "-" in version_name
    out_dir = os.environ.get("OUTPUT_DIR", "update-branch")
    out_files = ["update-beta.json"] if is_beta else ["update.json", "version.json"]

    min_supported_version_code = 1
    force_update = False

    out_json_path = os.path.join(out_dir, out_files[0])
    if os.path.exists(out_json_path):
        try:
            with open(out_json_path, "r", encoding="utf-8") as f:
                old_data = json.load(f)
                min_supported_version_code = old_data.get("minSupportedVersionCode", 1)
                force_update = old_data.get("forceUpdate", False)
        except Exception as e:
            print(f"Warning: Failed to read existing {out_json_path}: {e}")

    publish_time = datetime.date.today().isoformat()
    download_url = (
        f"https://github.com/{repo}/releases/tag/{tag}"
        if tag
        else f"https://github.com/{repo}/releases"
    )

    # APK 资产命名由 release-apk.yml 统一产出：trackr-<versionName>-<abi>.apk
    download_urls = {}
    if tag:
        asset_base = f"https://github.com/{repo}/releases/download/{tag}"
        download_urls = {
            "arm64-v8a": f"{asset_base}/trackr-{version_name}-arm64-v8a.apk",
            "armeabi-v7a": f"{asset_base}/trackr-{version_name}-armeabi-v7a.apk",
        }

    update_data = {
        "versionCode": version_code,
        "versionName": version_name,
        "minSupportedVersionCode": min_supported_version_code,
        "changelog": changelog,
        "downloadUrl": download_url,
        "downloadUrls": download_urls,
        "publishTime": publish_time,
        "forceUpdate": force_update
    }

    os.makedirs(out_dir, exist_ok=True)
    for filename in out_files:
        target = os.path.join(out_dir, filename)
        with open(target, "w", encoding="utf-8") as f:
            json.dump(update_data, f, ensure_ascii=False, indent=2)
            f.write("\n")

    print(f"Successfully updated {', '.join(out_files)} in {out_dir}:")
    print(json.dumps(update_data, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
