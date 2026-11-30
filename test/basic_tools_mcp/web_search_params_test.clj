(ns basic-tools-mcp.web-search-params-test
  "web_search hands the searcher the caller's raw params, and renders every
   key of the searcher's answer: a composite searcher's per-result
   :providers and its :answered / :failed lists reach the caller."
  (:require [basic-tools-mcp.tools.web :as tools-web]
            [basic-tools-mcp.web.api :as api]
            [basic-tools-mcp.web.search :as search]
            [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]))

(defrecord RecordingSearcher [seen answer]
  search/IWebSearcher
  (-searcher-id [_] :recording)
  (-search [_ _emitter query opts]
    (reset! seen {:query query :opts opts})
    answer))

(defn- with-searcher [searcher f]
  (let [old-searcher (api/default-searcher)
        old-emitter (api/default-emitter)]
    (try
      (api/set-default-searcher! searcher)
      (api/set-default-emitter! (search/make-noop-emitter))
      (f)
      (finally
        (api/set-default-searcher! old-searcher)
        (api/set-default-emitter! old-emitter)))))

(def composite-answer
  {:ok {:query "q" :provider "composite" :count 1
        :results [{:title "T" :url "https://a.org" :snippet "" :position 1 :providers ["firecrawl" "ddg-html"]}]
        :answered ["firecrawl" "ddg-html"]
        :failed [{:provider "ddgs:yahoo" :reason "ddgs/failed" :message "down"}]}})

(deftest raw-params-reach-the-searcher
  (let [seen (atom nil)]
    (with-searcher (->RecordingSearcher seen composite-answer)
      #(tools-web/handle-web-search {:command "search" :query "q" :max_results 3
                                     :categories ["github"] :time_range "week" "country" "de"}))
    (is (= "q" (:query @seen)))
    (is (= 3 (get-in @seen [:opts :max-results])))
    (testing "every param but the command, untouched"
      (is (= {:query "q" :max_results 3 :categories ["github"] :time_range "week" "country" "de"}
             (get-in @seen [:opts :params]))))))

(deftest the-whole-answer-is-rendered
  (let [resp (with-searcher (->RecordingSearcher (atom nil) composite-answer)
               #(tools-web/handle-web-search {:query "q"}))
        body (edn/read-string (get-in resp [:content 0 :text]))]
    (is (not (:isError resp)))
    (is (= ["firecrawl" "ddg-html"] (get-in body [:results 0 :providers])))
    (is (= ["firecrawl" "ddg-html"] (:answered body)))
    (is (= [{:provider "ddgs:yahoo" :reason "ddgs/failed" :message "down"}] (:failed body)))))

(deftest an-err-is-an-mcp-error
  (let [resp (with-searcher (->RecordingSearcher (atom nil) {:error :web/search-failed :message "every provider failed"})
               #(tools-web/handle-web-search {:query "q"}))]
    (is (:isError resp))
    (is (= "every provider failed" (get-in resp [:content 0 :text])))))
