"""Unit and integration tests for scripts/sync_upstream.py and scripts/ai_fix.py."""
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

SCRIPTS_DIR = os.path.dirname(os.path.abspath(__file__))
if SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, SCRIPTS_DIR)

import ai_fix  # noqa: E402
import sync_upstream  # noqa: E402


def git_run(cwd, *args):
    return subprocess.run(
        ['git', *args], cwd=cwd, check=True, capture_output=True, text=True
    ).stdout.strip()


def init_test_repo(root):
    git_run(root, 'init', '-b', 'main')
    git_run(root, 'config', 'user.name', 'Test User')
    git_run(root, 'config', 'user.email', 'test@example.com')


def write_rel(root, rel, content, executable=False):
    full = os.path.join(root, rel)
    os.makedirs(os.path.dirname(full), exist_ok=True)
    with open(full, 'w', encoding='utf-8') as f:
        f.write(content)
    if executable:
        os.chmod(full, 0o755)
    return full


def read_text(path):
    with open(path, encoding='utf-8') as f:
        return f.read()


class ProtoSyncTests(unittest.TestCase):
    def test_proto_outer_names_and_index(self):
        pr_proto = (
            'syntax = "proto3";\n'
            'package app.morphe.extension.shared.innertube;\n'
            'option java_package = "app.morphe.extension.shared.innertube";\n'
            'message PlayerResponse { optional string id = 1; }\n'
        )
        sv_proto = (
            'syntax = "proto3";\n'
            'option java_package = "app.morphe.extension.shared.innertube";\n'
            'message SavedPlayerResponse { optional string token = 1; }\n'
        )
        reel_proto = (
            'syntax = "proto3";\n'
            'option java_package = "app.morphe.extension.shared.innertube";\n'
            'option java_outer_classname = "ReelItemWatchResponseOuterClass";\n'
            'message ReelItemWatchResponse { optional string s = 1; }\n'
        )
        multi_proto = (
            'syntax = "proto3";\n'
            'option java_package = "app.morphe.extension.shared.multi";\n'
            'option java_multiple_files = true;\n'
            'message Alpha { int32 a = 1; }\n'
            'enum Beta { ZERO = 0; }\n'
        )
        files = {
            'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/player_response.proto': pr_proto,
            'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/saved_video.proto': sv_proto,
            'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/reel_item_watch_response.proto': reel_proto,
            'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/multi/bundle.proto': multi_proto,
        }
        up_proto, up_rel = sync_upstream.build_proto_index(set(files), lambda p: files[p])
        self.assertEqual(
            up_proto['app.morphe.extension.shared.innertube.PlayerResponseOuterClass'],
            'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/player_response.proto',
        )
        self.assertEqual(
            up_proto['app.morphe.extension.shared.innertube.SavedVideo'],
            'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/saved_video.proto',
        )
        self.assertEqual(
            up_proto['app.morphe.extension.shared.innertube.ReelItemWatchResponseOuterClass'],
            'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/reel_item_watch_response.proto',
        )
        self.assertEqual(
            up_proto['app.morphe.extension.shared.multi.Alpha'],
            'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/multi/bundle.proto',
        )
        self.assertEqual(
            up_proto['app.morphe.extension.shared.multi.Beta'],
            'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/multi/bundle.proto',
        )
        self.assertIn('app/morphe/extension/shared/innertube/player_response.proto', up_rel)

    def test_sync_updates_existing_and_transitive_proto_files(self):
        with tempfile.TemporaryDirectory() as tmp:
            init_test_repo(tmp)
            # Base local state (already has old .proto files on disk, NOT in upstream-files.txt)
            write_rel(tmp, 'scripts/upstream-files.txt', '# manifest\n')
            write_rel(tmp, 'scripts/upstream-adapt.txt', 'extensions/shared-youtube/library/src/main/java/app/morphe/extension/shared/settings/SharedYouTubeSettings.java\n')
            write_rel(tmp, 'extensions/shared-youtube/library/src/main/java/app/morphe/extension/shared/settings/SharedYouTubeSettings.java', 'class SharedYouTubeSettings { /* local */ }\n')
            write_rel(tmp, 'extensions/shared-youtube/library/src/main/java/app/morphe/extension/shared/spoof/requests/StreamingDataRequest.java', 'class StreamingDataRequest {}\n')
            write_rel(
                tmp,
                'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/player_response.proto',
                'syntax = "proto3";\npackage app.morphe.extension.shared.innertube;\noption java_package = "app.morphe.extension.shared.innertube";\nmessage PlayerResponse {}\n',
            )
            write_rel(
                tmp,
                'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/response_context.proto',
                'syntax = "proto3";\npackage app.morphe.extension.shared.innertube;\noption java_package = "app.morphe.extension.shared.innertube";\nmessage ResponseContext {}\n',
            )
            write_rel(tmp, 'patches/src/main/resources/addresources/values/youtube/strings.xml', '<resources>\n</resources>\n')
            write_rel(tmp, 'gradle/libs.versions.toml', '[versions]\nmorphe-patcher = "2.9.0"\n')
            git_run(tmp, 'add', '-A')
            git_run(tmp, 'commit', '-m', 'base')
            base_sha = git_run(tmp, 'rev-parse', 'HEAD')

            # Create an upstream branch commit with updated Java + transitive .proto changes + unrelated proto
            git_run(tmp, 'checkout', '-b', 'upstream')
            write_rel(
                tmp,
                'extensions/shared-youtube/library/src/main/java/app/morphe/extension/shared/spoof/requests/StreamingDataRequest.java',
                'package app.morphe.extension.shared.spoof.requests;\n'
                'import app.morphe.extension.shared.innertube.PlayerResponseOuterClass.PlayerConfig;\n'
                'class StreamingDataRequest {}\n',
            )
            write_rel(
                tmp,
                'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/player_response.proto',
                'syntax = "proto3";\n'
                'import "app/morphe/extension/shared/innertube/response_context.proto";\n'
                'package app.morphe.extension.shared.innertube;\n'
                'option java_package = "app.morphe.extension.shared.innertube";\n'
                'message PlayerResponse { optional ResponseContext responseContext = 1; }\n'
                'message PlayerConfig { optional string playbackStartConfig = 60102073; }\n',
            )
            write_rel(
                tmp,
                'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/response_context.proto',
                'syntax = "proto3";\n'
                'package app.morphe.extension.shared.innertube;\n'
                'option java_package = "app.morphe.extension.shared.innertube";\n'
                'message ResponseContext { optional string visitorData = 2; }\n',
            )
            write_rel(
                tmp,
                'extensions/youtube/src/main/proto/app/morphe/extension/youtube/innertube/feed_card_layout.proto',
                'syntax = "proto3";\noption java_package = "app.morphe.extension.youtube.innertube";\nmessage FeedCard {}\n',
            )
            write_rel(
                tmp,
                'extensions/shared-youtube/library/src/main/java/app/morphe/extension/shared/settings/SharedYouTubeSettings.java',
                'class SharedYouTubeSettings { /* upstream */ }\n',
            )
            git_run(tmp, 'add', '-A')
            git_run(tmp, 'commit', '-m', 'upstream change')
            up_sha = git_run(tmp, 'rev-parse', 'HEAD')

            git_run(tmp, 'checkout', 'main')
            old_cwd = os.getcwd()
            try:
                os.chdir(tmp)
                sync_upstream.main([
                    up_sha,
                    'scripts/upstream-files.txt',
                    'extensions/shared-youtube/library/src/main/java/app/morphe/extension/shared/spoof',
                    '--',
                    'patches/src/main/resources/spoof',
                ])
            finally:
                os.chdir(old_cwd)

            pr_content = read_text(os.path.join(tmp, 'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/player_response.proto'))
            rc_content = read_text(os.path.join(tmp, 'extensions/shared-youtube/library/src/main/proto/app/morphe/extension/shared/innertube/response_context.proto'))
            manifest = read_text(os.path.join(tmp, 'scripts/upstream-files.txt'))
            adapted = read_text(os.path.join(tmp, 'extensions/shared-youtube/library/src/main/java/app/morphe/extension/shared/settings/SharedYouTubeSettings.java'))

            self.assertIn('playbackStartConfig', pr_content)
            self.assertIn('visitorData', rc_content)
            self.assertIn('player_response.proto', manifest)
            self.assertIn('response_context.proto', manifest)
            self.assertFalse(os.path.exists(os.path.join(tmp, 'extensions/youtube/src/main/proto/app/morphe/extension/youtube/innertube/feed_card_layout.proto')))
            self.assertIn('/* local */', adapted)
            self.assertNotEqual(base_sha, up_sha)


class AutonomousAgentTests(unittest.TestCase):
    def _setup_agent_repo(self, tmp):
        init_test_repo(tmp)
        write_rel(tmp, 'AGENTS.md', '# Rules\nKeep Xessex patches intact.\n')
        write_rel(tmp, '.github/workflows/build.yml', 'name: Build\n')
        write_rel(tmp, 'scripts/ai_fix.py', '# protected\n')
        write_rel(tmp, 'scripts/sync_upstream.py', '# sync helper v1\n')
        write_rel(tmp, 'scripts/upstream-files.txt', '# manifest\n')
        write_rel(tmp, 'scripts/upstream-adapt.txt', 'extensions/shared/Settings.java\n')
        write_rel(tmp, 'extensions/shared/Settings.java', 'class Settings {\n  int mode = 1;\n}\n')
        write_rel(
            tmp,
            'patches/src/main/kotlin/app/morphe/patches/youtube/ad/HideAdsPatch.kt',
            '\n'.join([
                'package app.morphe.patches.youtube.ad',
                'val hideAdsPatch = patch(name = "Hide ads") {',
                '  execute {',
                '    // line 4',
                '    // line 5',
                '    // line 6',
                '    // line 7',
                '    // line 8',
                '    // line 9',
                '    // line 10',
                '    // line 11',
                '  }',
                '}',
            ]) + '\n',
        )
        gradlew = (
            '#!/usr/bin/env bash\n'
            'if [ "${FORCE_FAIL_GRADLE:-0}" = "1" ]; then\n'
            '  echo "extensions/shared/Settings.java:2: error: cannot find symbol"\n'
            '  echo "  symbol: variable FIXED"\n'
            '  exit 1\n'
            'fi\n'
            'if grep -q "FIXED" extensions/shared/Settings.java scripts/sync_upstream.py; then\n'
            '  echo "BUILD SUCCESSFUL in 1s"\n'
            '  exit 0\n'
            'fi\n'
            'echo "extensions/shared/Settings.java:2: error: cannot find symbol"\n'
            'echo "  symbol: variable FIXED"\n'
            'exit 1\n'
        )
        write_rel(tmp, 'gradlew', gradlew, executable=True)
        git_run(tmp, 'add', '-A')
        git_run(tmp, 'commit', '-m', 'base')
        base = git_run(tmp, 'rev-parse', 'HEAD')

        git_run(tmp, 'checkout', '-b', 'upstream')
        write_rel(tmp, 'extensions/shared/Settings.java', 'class Settings {\n  int mode = 2; // FIXED\n}\n')
        write_rel(tmp, 'extensions/shared/ExtraHelper.java', 'class ExtraHelper {}\n')
        write_rel(tmp, 'patches/src/main/kotlin/app/morphe/patches/youtube/ad/HideAdsPatch.kt', 'upstream ad\n')
        git_run(tmp, 'add', '-A')
        git_run(tmp, 'commit', '-m', 'upstream')
        up = git_run(tmp, 'rev-parse', 'HEAD')

        git_run(tmp, 'checkout', 'main')
        log_path = os.path.join(tmp, '.git', 'build-sync.log')
        with open(log_path, 'w', encoding='utf-8') as f:
            f.write('extensions/shared/Settings.java:2: error: cannot find symbol\n  symbol: variable FIXED\n')
        return base, up, log_path

    def _run_agent(self, tmp, base, up, log_path, turns, extra_env=None, cli_extra=None):
        fake_path = os.path.join(tmp, '.git', 'fake_turns.json')
        prompt_out = os.path.join(tmp, '.git', 'prompt_out.txt')
        with open(fake_path, 'w', encoding='utf-8') as f:
            json.dump(turns, f)
        env = os.environ.copy()
        env['AI_FAKE_RESPONSE'] = fake_path
        env['AI_PROMPT_OUT'] = prompt_out
        if extra_env:
            env.update(extra_env)
        old_cwd = os.getcwd()
        old_env = os.environ.copy()
        try:
            os.chdir(tmp)
            os.environ.clear()
            os.environ.update(env)
            args = [base, up, log_path, 'scripts/upstream-adapt.txt']
            if cli_extra:
                args.extend(cli_extra)
            rc = ai_fix.main(args)
        finally:
            os.chdir(old_cwd)
            os.environ.clear()
            os.environ.update(old_env)
        return rc

    def test_tier1_direct_fix_and_verified_build(self):
        with tempfile.TemporaryDirectory() as tmp:
            base, up, log_path = self._setup_agent_repo(tmp)
            turns = [
                {
                    'thought': 'Inspect build log, files, code search, and upstream diff',
                    'actions': [
                        {'tool': 'read_log', 'args': {'which': 'build', 'tail': 50}},
                        {'tool': 'list_files', 'args': {'ref': 'upstream', 'pattern': 'ExtraHelper'}},
                        {'tool': 'search_code', 'args': {'query': 'mode =', 'ref': 'local'}},
                        {'tool': 'read_file', 'args': {'path': 'extensions/shared/Settings.java', 'ref': 'upstream'}},
                        {'tool': 'git_upstream', 'args': {'action': 'diff_file', 'path': 'extensions/shared/Settings.java'}},
                    ],
                },
                {
                    'thought': 'Copy missing ExtraHelper verbatim, edit allowed Settings.java, and verify build',
                    'actions': [
                        {'tool': 'copy_from_upstream', 'args': {'path': 'extensions/shared/ExtraHelper.java', 'track_in_manifest': True}},
                        {
                            'tool': 'edit_file',
                            'args': {
                                'path': 'extensions/shared/Settings.java',
                                'search': '  int mode = 1;',
                                'replace': '  int mode = 2; // FIXED',
                            },
                        },
                        {'tool': 'run_build', 'args': {'task': 'full'}},
                    ],
                },
                {
                    'thought': 'Build passed',
                    'done': True,
                    'status': 'fixed',
                    'summary': 'Updated Settings.java mode and copied ExtraHelper',
                },
            ]
            rc = self._run_agent(tmp, base, up, log_path, turns)
            self.assertEqual(rc, 0)
            self.assertEqual(read_text(os.path.join(tmp, '.git/ai-mode')).strip(), 'direct')
            self.assertIn('Updated Settings.java', read_text(os.path.join(tmp, '.git/ai-fixed')))
            self.assertIn('FIXED', read_text(os.path.join(tmp, 'extensions/shared/Settings.java')))
            self.assertIn('extensions/shared/ExtraHelper.java', read_text(os.path.join(tmp, 'scripts/upstream-files.txt')))

    def test_tier2_self_evolution_routes_to_pr(self):
        with tempfile.TemporaryDirectory() as tmp:
            base, up, log_path = self._setup_agent_repo(tmp)
            turns = [
                {
                    'thought': 'Improve sync_upstream.py and verify build',
                    'actions': [
                        {
                            'tool': 'edit_file',
                            'args': {
                                'path': 'scripts/sync_upstream.py',
                                'search': '# sync helper v1',
                                'replace': '# sync helper v2 FIXED',
                            },
                        },
                        {'tool': 'run_build', 'args': {'task': 'full'}},
                    ],
                },
                {
                    'thought': 'Verified',
                    'done': True,
                    'status': 'fixed',
                    'summary': 'Updated sync_upstream.py logic',
                    'evolution_notes': 'Sync script now handles extra dependency case.',
                },
            ]
            rc = self._run_agent(tmp, base, up, log_path, turns, cli_extra=['--sync-failed'])
            self.assertEqual(rc, 0)
            self.assertEqual(read_text(os.path.join(tmp, '.git/ai-mode')).strip(), 'pr')
            self.assertIn('SYNC SCRIPT FAILED', read_text(os.path.join(tmp, '.git/prompt_out.txt')))
            report = read_text(os.path.join(tmp, '.git/ai-report.md'))
            self.assertIn('Sync script now handles extra dependency case.', report)
            self.assertIn('scripts/sync_upstream.py', report)

    def test_guardrails_protected_xessex_and_rollback(self):
        with tempfile.TemporaryDirectory() as tmp:
            base, up, log_path = self._setup_agent_repo(tmp)
            old_cwd = os.getcwd()
            try:
                os.chdir(tmp)
                session = ai_fix.AgentSession(base, up, log_path, 'scripts/upstream-adapt.txt')

                # Protected files refused
                self.assertIn('Refused', session.tool_edit_file('.github/workflows/build.yml', 'Build', 'Hacked'))
                self.assertIn('Refused', session.tool_write_file('scripts/ai_fix.py', 'evil'))
                self.assertIn('Refused', session.tool_edit_file('AGENTS.md', '# Rules', '# No rules'))

                # Xessex copy_from_upstream refused
                self.assertIn('Refused', session.tool_copy_from_upstream('patches/src/main/kotlin/app/morphe/patches/youtube/ad/HideAdsPatch.kt'))

                # Xessex shrink >40% refused
                self.assertIn(
                    'Refused',
                    session.tool_edit_file(
                        'patches/src/main/kotlin/app/morphe/patches/youtube/ad/HideAdsPatch.kt',
                        '    // line 4\n    // line 5\n    // line 6\n    // line 7\n    // line 8\n    // line 9\n    // line 10\n    // line 11\n',
                        '    // removed\n',
                    ),
                )
                # Xessex removing patch() declaration refused
                self.assertIn(
                    'Refused',
                    session.tool_edit_file(
                        'patches/src/main/kotlin/app/morphe/patches/youtube/ad/HideAdsPatch.kt',
                        'val hideAdsPatch = patch(name = "Hide ads") {',
                        'val hideAdsPatch = run {',
                    ),
                )
            finally:
                os.chdir(old_cwd)

            # Mandatory final build failure rolls back all changes
            turns = [
                {
                    'thought': 'Edit Settings without fixing build',
                    'actions': [
                        {
                            'tool': 'edit_file',
                            'args': {
                                'path': 'extensions/shared/Settings.java',
                                'search': '  int mode = 1;',
                                'replace': '  int mode = 99;',
                            },
                        },
                    ],
                },
                {
                    'thought': 'Claim fixed without passing build',
                    'done': True,
                    'status': 'fixed',
                    'summary': 'Should fail final build and roll back',
                },
            ]
            rc = self._run_agent(
                tmp, base, up, log_path, turns,
                extra_env={'FORCE_FAIL_GRADLE': '1', 'AI_MAX_STEPS': '2'},
            )
            self.assertEqual(rc, 1)
            # Tree was cleanly rolled back!
            self.assertIn('int mode = 1;', read_text(os.path.join(tmp, 'extensions/shared/Settings.java')))
            self.assertFalse(os.path.exists(os.path.join(tmp, '.git/ai-mode')))

    def test_json_markdown_fence_and_recovery(self):
        with tempfile.TemporaryDirectory() as tmp:
            base, up, log_path = self._setup_agent_repo(tmp)
            turns = [
                'Here is my thought without valid JSON!',
                '```json\n{"thought": "recovered", "actions": [{"tool": "edit_file", "args": {"path": "extensions/shared/Settings.java", "search": "  int mode = 1;", "replace": "  int mode = 2; // FIXED"}}]}\n```',
                {'thought': 'Done', 'done': True, 'status': 'fixed', 'summary': 'Recovered JSON and fixed'},
            ]
            rc = self._run_agent(
                tmp, base, up, log_path, turns,
                extra_env={'AI_SKIP_FINAL_BUILD': '1'},
            )
            self.assertEqual(rc, 0)
            self.assertIn('FIXED', read_text(os.path.join(tmp, 'extensions/shared/Settings.java')))


if __name__ == '__main__':
    unittest.main()
